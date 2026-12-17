package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentController
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

data class LinuxCommandResult(val success: Boolean, val output: String)

/** Runs one user-requested command inside the installed distro, not on Android's host shell. */
class LinuxCommandRunner(private val linux: LinuxEnvironmentController) {
    fun run(command: String, workspace: File, environment: Map<String, String> = emptyMap()): LinuxCommandResult {
        var outputFile: File? = null
        return try {
            require(workspace.isDirectory) { "Project folder is missing" }
            val spec = linux.commandSpec(command, workspace, environment)
            val log = File(workspace.parentFile, ".kubedroid-command-${UUID.randomUUID()}.log")
            outputFile = log
            val process = ProcessBuilder(spec.argumentVector())
                .directory(File(spec.workingDir))
                .apply { this.environment().putAll(spec.environment) }
                .redirectErrorStream(true)
                .redirectOutput(log)
                .start()
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                LinuxCommandResult(false, "Command timed out")
            } else {
                val text = readLimited(log).trim()
                LinuxCommandResult(process.exitValue() == 0, text.ifBlank { if (process.exitValue() == 0) "Done" else "Command failed" })
            }
        } catch (failure: Exception) {
            LinuxCommandResult(false, failure.message ?: "Command failed")
        } finally {
            outputFile?.delete()
        }
    }

    private fun readLimited(file: File): String = ByteArrayOutputStream().use { output ->
        file.inputStream().use { input ->
            val buffer = ByteArray(8 * 1024)
            while (output.size() < MAX_OUTPUT) {
                val count = input.read(buffer, 0, minOf(buffer.size, MAX_OUTPUT - output.size()))
                if (count < 0) break
                output.write(buffer, 0, count)
            }
        }
        output.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val TIMEOUT_SECONDS = 120L
        private const val MAX_OUTPUT = 64 * 1024
    }
}
