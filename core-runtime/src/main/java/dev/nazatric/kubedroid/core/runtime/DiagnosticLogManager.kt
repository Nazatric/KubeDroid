package dev.nazatric.kubedroid.core.runtime

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Writes a bounded, redacted diagnostic session locally and mirrors it to Download/Logs. */
class DiagnosticLogManager(
    context: Context,
    private val isEnabled: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val appContext = context.applicationContext
    private val filesDirectory = appContext.filesDir
    private val sessionFile: File by lazy {
        File(filesDirectory, "diagnostics/${sessionName(clock())}.log").also { it.parentFile?.mkdirs() }
    }
    private val lock = Any()
    private var byteCount = 0L

    fun log(component: String, event: String, detail: String = "") {
        if (!isEnabled()) return
        val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(Date(clock()))
        val safe = DiagnosticSecretRedactor.redact("$timestamp [$component] $event $detail")
            .replace('\r', ' ').replace('\n', ' ')
        synchronized(lock) {
            runCatching {
                val line = (safe + "\n").toByteArray(Charsets.UTF_8)
                if (byteCount + line.size > MAX_SESSION_BYTES) return
                FileOutputStream(sessionFile, true).use { stream ->
                    stream.write(line)
                    stream.fd.sync()
                }
                byteCount += line.size
                syncToDownloadsLocked()
            }
        }
    }

    /** Returns the public export URI/path when available. */
    fun exportCurrent(): String? = synchronized(lock) {
        runCatching { syncToDownloadsLocked() }.getOrNull()
    }

    fun exportText(filename: String, text: String): String? = synchronized(lock) {
        val safeName = filename.filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }.take(80)
            .ifBlank { "diagnostic.txt" }
        val safeText = DiagnosticSecretRedactor.redact(text).take(MAX_SESSION_BYTES.toInt())
        runCatching { writePublicFile(safeName, safeText.toByteArray(Charsets.UTF_8)) }.getOrNull()
    }

    fun currentLogText(): String? = synchronized(lock) {
        runCatching { sessionFile.takeIf(File::isFile)?.readText(Charsets.UTF_8) }.getOrNull()
            ?.let(DiagnosticSecretRedactor::redact)
    }

    private fun syncToDownloadsLocked(): String? {
        if (!sessionFile.isFile) return null
        return writePublicFile(sessionFile.name, sessionFile.readBytes())
    }

    private fun writePublicFile(filename: String, contents: ByteArray): String? {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = appContext.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
            val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/Logs/"
            val existing: Uri? = resolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), selection, arrayOf(filename, relativePath), null)
                ?.use { cursor -> if (cursor.moveToFirst()) Uri.withAppendedPath(collection, cursor.getLong(0).toString()) else null }
            val uri = existing ?: resolver.insert(collection, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            }) ?: return null
            resolver.openOutputStream(uri, "wt")?.use { it.write(contents) } ?: return null
            return uri.toString()
        }
        @Suppress("DEPRECATION")
        val directory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Logs")
        if (!directory.exists() && !directory.mkdirs()) return null
        val target = File(directory, filename)
        val temporary = File(directory, "$filename.tmp")
        FileOutputStream(temporary).use { output ->
            output.write(contents)
            output.fd.sync()
        }
        if (!temporary.renameTo(target)) {
            temporary.writeBytes(contents)
            temporary.delete()
        }
        return target.absolutePath
    }

    private fun sessionName(time: Long): String =
        "kubedroid-${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date(time))}-${UUID.randomUUID().toString().take(8)}"

    companion object {
        const val MAX_SESSION_BYTES = 5L * 1024L * 1024L
    }
}
