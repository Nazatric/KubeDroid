package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.ProviderKeyVault
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentController
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

data class LinuxCommandResult(val success: Boolean, val output: String)

/** Runs one user-requested command inside the installed distro, not on Android's host shell. */
class LinuxCommandRunner(
    private val linux: LinuxEnvironmentController,
    private val providerVault: ProviderKeyVault? = null,
) {
    fun run(command: String, workspace: File, environment: Map<String, String> = emptyMap()): LinuxCommandResult = try {
        require(workspace.isDirectory) { "Project folder is missing" }
        val spec = linux.commandSpec(command, workspace, environment)
        val process = ProcessBuilder(spec.argumentVector().toList()).apply {
            directory(File(spec.workingDir))
            environment().putAll(spec.environment)
            redirectErrorStream(true)
        }.start()
        val output = ByteArrayOutputStream()
        val reader = Thread {
            process.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                var remaining = MAX_OUTPUT
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (remaining > 0) {
                        val saved = minOf(count, remaining)
                        output.write(buffer, 0, saved)
                        remaining -= saved
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            LinuxCommandResult(false, "Command timed out")
        } else {
            reader.join(2_000)
            val raw = output.toString(Charsets.UTF_8.name()).trim()
            val safe = providerVault?.let { vault -> runCatching { vault.redact(raw) }.getOrDefault("Command output unavailable") } ?: raw
            LinuxCommandResult(process.exitValue() == 0, safe.ifBlank { if (process.exitValue() == 0) "Done" else "Command failed" })
        }
    } catch (failure: Exception) {
        val message = failure.message ?: "Command failed"
        LinuxCommandResult(false, providerVault?.let { vault -> runCatching { vault.redact(message) }.getOrDefault("Command failed") } ?: message)
    }

    companion object {
        private const val TIMEOUT_SECONDS = 120L
        private const val MAX_OUTPUT = 64 * 1024
    }
}
