package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.ProviderKeyVault
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentController
import dev.nazatric.kubedroid.core.runtime.DiagnosticSecretRedactor
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class LinuxCommandResult(val success: Boolean, val output: String)

/** Runs one user-requested command inside the installed distro, not on Android's host shell. */
class LinuxCommandRunner(
    private val linux: LinuxEnvironmentController,
    private val providerVault: ProviderKeyVault? = null,
) {
    fun run(
        command: String,
        workspace: File,
        environment: Map<String, String> = emptyMap(),
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
    ): LinuxCommandResult = try {
        require(timeoutSeconds > 0) { "Command timeout must be positive" }
        require(workspace.isDirectory) { "Project folder is missing" }
        val spec = linux.commandSpec(command, workspace, environment)
        val process = ProcessBuilder(spec.argumentVector().toList()).apply {
            directory(File(spec.workingDir))
            environment().putAll(spec.environment)
            redirectErrorStream(true)
        }.start()
        val output = ByteArrayOutputStream()
        val reader = Thread({
            runCatching {
                process.inputStream.use { input ->
                    val buffer = ByteArray(8 * 1024)
                    var remaining = MAX_OUTPUT
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (remaining > 0) {
                            val saved = minOf(count, remaining)
                            synchronized(output) { output.write(buffer, 0, saved) }
                            remaining -= saved
                        }
                    }
                }
            }
        }, "kubedroid-command-output").apply { isDaemon = true; start() }
        val finished = try {
            process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        } catch (interrupted: InterruptedException) {
            stopProcessAndJoin(process, reader)
            Thread.currentThread().interrupt()
            throw interrupted
        }
        if (!finished) {
            stopProcessAndJoin(process, reader)
            LinuxCommandResult(false, "Command timed out")
        } else {
            joinReaderBounded(reader, READER_JOIN_MILLIS)
            if (reader.isAlive) {
                runCatching { process.inputStream.close() }
                joinReaderBounded(reader, READER_JOIN_MILLIS)
            }
            val raw = synchronized(output) { output.toString(Charsets.UTF_8.name()).trim() }
            val safe = providerVault?.let { vault -> runCatching { vault.redact(raw) }.getOrDefault("Command output unavailable") } ?: raw
            LinuxCommandResult(process.exitValue() == 0, safe.ifBlank { if (process.exitValue() == 0) "Done" else "Command failed" })
        }
    } catch (failure: Exception) {
        val message = failure.message ?: "Command failed"
        LinuxCommandResult(false, providerVault?.let { vault -> runCatching { vault.redact(message) }.getOrDefault("Command failed") } ?: message)
    }

    suspend fun runStreaming(
        command: String,
        workspace: File,
        environment: Map<String, String> = emptyMap(),
        timeoutSeconds: Long = 300,
        onOutput: (String) -> Unit,
    ): LinuxCommandResult = withContext(Dispatchers.IO) {
        require(timeoutSeconds > 0) { "Command timeout must be positive" }
        require(workspace.isDirectory) { "Project folder is missing" }
        val spec = linux.commandSpec(command, workspace, environment)
        val process = ProcessBuilder(spec.argumentVector().toList()).apply {
            directory(File(spec.workingDir))
            environment().putAll(spec.environment)
            redirectErrorStream(true)
        }.start()
        val output = ByteArrayOutputStream()
        val reader = Thread({
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
                        synchronized(output) {
                            val room = MAX_OUTPUT - output.size()
                            if (room > 0) output.write(bytes, 0, minOf(bytes.size, room))
                        }
                        val safeLine = providerVault?.let { vault -> runCatching { vault.redact(line) }.getOrDefault("[output hidden]") } ?: line
                        onOutput(DiagnosticSecretRedactor.redact(safeLine).take(500))
                    }
                }
            }
        }, "kubedroid-command-stream").apply { isDaemon = true; start() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        try {
            while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
                currentCoroutineContext().ensureActive()
                if (System.nanoTime() >= deadline) {
                    process.destroyForcibly()
                    return@withContext LinuxCommandResult(false, "Command timed out")
                }
            }
            joinReaderBounded(reader, 2_000)
            if (reader.isAlive) {
                runCatching { process.inputStream.close() }
                joinReaderBounded(reader, READER_JOIN_MILLIS)
            }
            val raw = synchronized(output) { output.toString(Charsets.UTF_8.name()).trim() }
            val safe = providerVault?.let { vault -> runCatching { vault.redact(raw) }.getOrDefault("Command output unavailable") } ?: raw
            LinuxCommandResult(process.exitValue() == 0, DiagnosticSecretRedactor.redact(safe).ifBlank { if (process.exitValue() == 0) "Done" else "Command failed" })
        } finally {
            if (process.isAlive) stopProcessAndJoin(process, reader)
            else if (reader.isAlive) {
                runCatching { process.inputStream.close() }
                joinReaderBounded(reader, READER_JOIN_MILLIS)
            }
        }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_SECONDS = 120L
        private const val MAX_OUTPUT = 64 * 1024
        private const val READER_JOIN_MILLIS = 1_000L
    }
}

internal fun stopProcessAndJoin(process: Process, reader: Thread) {
    var interrupted = false
    if (process.isAlive) {
        runCatching { process.destroy() }
        try {
            if (!process.waitFor(250, TimeUnit.MILLISECONDS)) process.destroyForcibly()
        } catch (_: InterruptedException) {
            interrupted = true
            runCatching { process.destroyForcibly() }
        }
        try {
            process.waitFor(1, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            interrupted = true
        }
    }
    runCatching { process.inputStream.close() }
    try {
        reader.join(1_000)
    } catch (_: InterruptedException) {
        interrupted = true
    }
    if (interrupted) Thread.currentThread().interrupt()
}

internal fun joinReaderBounded(reader: Thread, timeoutMillis: Long) {
    try {
        reader.join(timeoutMillis)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
    }
}
