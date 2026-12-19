package dev.nazatric.kubedroid.core.runtime

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dev.nazatric.kubedroid.agent.DiagnosticLogSink
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

interface MediaStoreLogSink {
    fun createEntry(filename: String, mimeType: String, relativePath: String): String?
    fun overwriteEntry(uri: String, content: ByteArray)
}

/** One file and one URI for a session. Each append is redacted and synced locally first. */
class DiagnosticLogSession(
    val file: File,
    val filename: String,
    private val sink: MediaStoreLogSink,
    private val maxBytes: Long = DiagnosticLogManager.MAX_SESSION_BYTES,
) {
    private val lock = Any()
    private val buffer = StringBuilder()
    private var byteCount = 0L
    private var dirty = false
    val sessionMediaStoreUri: String?

    init {
        require(file.parentFile?.exists() == true || file.parentFile?.mkdirs() == true) { "Could not create diagnostic storage" }
        file.writeBytes(ByteArray(0))
        sessionMediaStoreUri = runCatching {
            sink.createEntry(filename, "text/plain", DOWNLOADS_LOGS_PATH)
        }.getOrNull()
    }

    fun appendLine(line: String): Boolean = synchronized(lock) {
        val safeLine = DiagnosticSecretRedactor.redact(line).replace('\r', ' ').replace('\n', ' ')
        val encoded = (safeLine + "\n").toByteArray(Charsets.UTF_8)
        if (byteCount + encoded.size > maxBytes) return@synchronized false
        FileOutputStream(file, true).use { output ->
            output.write(encoded)
            output.fd.sync()
        }
        buffer.append(safeLine).append('\n')
        byteCount += encoded.size
        dirty = true
        true
    }

    fun flush(): String? = synchronized(lock) {
        val uri = sessionMediaStoreUri ?: return@synchronized null
        if (!dirty) return@synchronized uri
        val synced = runCatching { sink.overwriteEntry(uri, buffer.toString().toByteArray(Charsets.UTF_8)) }
        if (synced.isSuccess) dirty = false else return@synchronized null
        uri
    }

    fun content(): String = synchronized(lock) { buffer.toString() }
    fun isDirty(): Boolean = synchronized(lock) { dirty }

    companion object {
        const val DOWNLOADS_LOGS_PATH = "Download/Logs/"
    }
}

/** Opt-in diagnostics. Appends are serialized; public writes are batched and reuse one session URI. */
class DiagnosticLogManager(
    context: Context,
    private val isEnabled: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val mediaStoreSink: MediaStoreLogSink? = null,
) : DiagnosticLogSink, AutoCloseable {
    private val appContext = context.applicationContext
    private val logDirectory = File(appContext.filesDir, "diagnostic_logs")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val commands = Channel<Command>(Channel.UNLIMITED)
    private val lock = Any()
    private var activeSession: DiagnosticLogSession? = null
    private var flushJob: Job? = null
    private val sink = mediaStoreSink ?: AndroidMediaStoreLogSink(appContext)

    private val worker = scope.launch {
        try {
            for (command in commands) process(command)
        } finally {
            scope.coroutineContext[Job]?.cancel()
        }
    }

    init {
        if (isEnabled()) commands.trySend(Command.Enable)
    }

    override fun event(category: String, eventName: String, details: String) = enqueueEvent("INFO", category, eventName, details)

    override fun critical(category: String, eventName: String, details: String) = enqueueEvent("ERROR", category, eventName, details)

    fun log(category: String, eventName: String, details: String = "") = event(category, eventName, details)

    private fun enqueueEvent(level: String, category: String, eventName: String, details: String) {
        val tag = diagnosticTagForCategory(category).trim().trim('[', ']')
        val message = if (details.isBlank()) eventName else "$eventName $details"
        val safeMessage = DiagnosticSecretRedactor.redact(message)
        commands.trySend(Command.Append(level, tag, safeMessage, shouldFlushImmediately(level, tag, safeMessage)))
    }

    fun setEnabled(enabled: Boolean) {
        commands.trySend(if (enabled) Command.Enable else Command.Disable)
    }

    suspend fun flushNow(): String? {
        val result = CompletableDeferred<String?>()
        commands.send(Command.Flush(result))
        return result.await()
    }

    /** Export the current session; the same session MediaStore entry is overwritten. */
    fun exportCurrent(): String? = synchronized(lock) { activeSession?.flush() }

    fun currentLogText(): String? = synchronized(lock) {
        activeSession?.file?.takeIf(File::isFile)?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
    }

    /** Used by crash recovery before Android's uncaught-exception handler terminates the process. */
    fun exportText(filename: String, text: String): String? {
        val cleanName = filename.filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }.take(100)
            .ifBlank { "kubedroid-crash.txt" }
        val safe = DiagnosticSecretRedactor.redact(text).take(MAX_CRASH_EXPORT_CHARS).toByteArray(Charsets.UTF_8)
        return runCatching {
            val uri = sink.createEntry(cleanName, "text/plain", DiagnosticLogSession.DOWNLOADS_LOGS_PATH) ?: return null
            sink.overwriteEntry(uri, safe)
            uri
        }.getOrNull()
    }

    override fun close() {
        commands.trySend(Command.Flush())
        commands.close()
        worker.invokeOnCompletion { scope.coroutineContext[Job]?.cancel() }
    }

    private suspend fun process(command: Command) {
        synchronized(lock) {
            runCatching {
                when (command) {
                    Command.Enable -> startSessionIfNeeded()
                    Command.Disable -> {
                        activeSession?.flush()
                        activeSession = null
                        flushJob?.cancel()
                        flushJob = null
                    }
                    is Command.Append -> {
                        if (!isEnabled()) {
                            activeSession?.flush()
                            activeSession = null
                            flushJob?.cancel()
                            flushJob = null
                        } else {
                            startSessionIfNeeded()
                            val session = activeSession ?: return
                            val timestamp = timestamp(clock())
                            session.appendLine(formatDiagnosticLine(timestamp, command.level, command.tag, command.message))
                            if (command.flushImmediately) {
                                flushJob?.cancel()
                                flushJob = null
                                session.flush()
                            } else scheduleFlush()
                        }
                    }
                    is Command.Flush -> {
                        val result = activeSession?.flush()
                        flushJob?.cancel()
                        flushJob = null
                        command.result?.complete(result)
                    }
                }
            }.onFailure { failure ->
                if (command is Command.Flush) command.result?.completeExceptionally(failure)
            }
        }
    }

    private fun startSessionIfNeeded() {
        if (activeSession != null || !isEnabled()) return
        val filename = "kubedroid-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(clock()))}-${SESSION_COUNTER.incrementAndGet()}.txt"
        activeSession = DiagnosticLogSession(File(logDirectory, filename), filename, sink)
    }

    private fun scheduleFlush() {
        flushJob?.cancel()
        flushJob = scope.launch {
            delay(PUBLIC_SYNC_INTERVAL_MILLIS)
            runCatching { commands.send(Command.Flush()) }
        }
    }

    private fun timestamp(time: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date(time))

    private fun shouldFlushImmediately(level: String, tag: String, message: String): Boolean =
        level.equals("ERROR", ignoreCase = true) || tag.equals("CRASH", ignoreCase = true) ||
            (tag.equals("ACP", ignoreCase = true) && message.contains("session/prompt complete", ignoreCase = true))

    private sealed interface Command {
        data object Enable : Command
        data object Disable : Command
        data class Append(val level: String, val tag: String, val message: String, val flushImmediately: Boolean) : Command
        data class Flush(val result: CompletableDeferred<String?>? = null) : Command
    }

    private class AndroidMediaStoreLogSink(private val context: Context) : MediaStoreLogSink {
        override fun createEntry(filename: String, mimeType: String, relativePath: String): String? {
            if (Build.VERSION.SDK_INT < 29) {
                @Suppress("DEPRECATION")
                val directory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Logs")
                if (!directory.exists() && !directory.mkdirs()) return null
                val file = File(directory, filename)
                if (!file.exists() && !file.createNewFile()) return null
                return Uri.fromFile(file).toString()
            }
            return context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            })?.toString()
        }

        override fun overwriteEntry(uri: String, content: ByteArray) {
            val parsedUri = Uri.parse(uri)
            if (Build.VERSION.SDK_INT < 29) {
                val file = File(requireNotNull(parsedUri.path))
                FileOutputStream(file, false).use { output ->
                    output.write(content)
                    output.fd.sync()
                }
            } else {
                context.contentResolver.openOutputStream(parsedUri, "wt")?.use { it.write(content) }
                    ?: error("Could not open diagnostic download")
            }
        }
    }

    companion object {
        const val MAX_SESSION_BYTES = 5L * 1024L * 1024L
        const val PUBLIC_SYNC_INTERVAL_MILLIS = 3_000L
        private const val MAX_CRASH_EXPORT_CHARS = 256 * 1024
        private val SESSION_COUNTER = AtomicLong()

        internal fun formatDiagnosticLine(timestamp: String, level: String, rawTag: String, message: String): String {
            val tag = rawTag.trim().trim('[', ']')
            return "$timestamp [${level.trim('[', ']')}] [$tag] ${DiagnosticSecretRedactor.redact(message)}"
        }

        internal fun diagnosticTagForCategory(category: String): String = when (category.lowercase(Locale.US)) {
            "gui", "desktop" -> "[DESKTOP]"
            "agent", "acp" -> "[ACP]"
            "runtime", "linux", "terminal" -> "[LINUX]"
            "mcp" -> "[MCP]"
            "crash" -> "[CRASH]"
            else -> "[APP]"
        }
    }
}
