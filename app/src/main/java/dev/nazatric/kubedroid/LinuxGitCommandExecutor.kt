package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.GitCommandExecutor
import dev.nazatric.kubedroid.core.agent.GitResult
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentController
import java.io.File
import java.util.UUID

/** Git credentials are supplied only to a single Linux process, never to a remote or Git config. */
class LinuxGitCommandExecutor(private val commands: LinuxCommandRunner) : GitCommandExecutor {
    constructor(linux: LinuxEnvironmentController) : this(LinuxCommandRunner(linux))

    override fun execute(arguments: List<String>, directory: File, token: String?): GitResult {
        var helper: File? = null
        return try {
            require(directory.isDirectory) { "Project folder is missing" }
            val mappedArguments = arguments.toMutableList()
            if (mappedArguments.firstOrNull() == "clone") {
                val targetIndex = mappedArguments.lastIndex
                if (targetIndex > 0 && File(mappedArguments[targetIndex]).isAbsolute) {
                    mappedArguments[targetIndex] = File(mappedArguments[targetIndex]).name
                }
            } else {
                val root = directory.canonicalFile.toPath()
                mappedArguments.indices.forEach { index ->
                    val value = mappedArguments[index]
                    val path = runCatching { File(value).canonicalFile.toPath() }.getOrNull()
                    if (File(value).isAbsolute && path != null && path.startsWith(root)) {
                        val relative = root.relativize(path).toString().replace(File.separatorChar, '/')
                        mappedArguments[index] = if (relative.isEmpty()) "/workspace" else "/workspace/$relative"
                    }
                }
            }
            val commandEnvironment = mutableMapOf(
                "GIT_TERMINAL_PROMPT" to "0",
                "GIT_CONFIG_COUNT" to "1",
                "GIT_CONFIG_KEY_0" to "credential.helper",
                "GIT_CONFIG_VALUE_0" to "",
            )
            if (!token.isNullOrBlank()) {
                val askPassFile = File(directory, ".kubedroid-askpass-${UUID.randomUUID()}.sh").apply {
                    writeText("#!/bin/sh\ncase \"${'$'}1\" in *sername*) printf '%s\\n' 'x-access-token' ;; *) printf '%s\\n' \"${'$'}KUBEDROID_GIT_TOKEN\" ;; esac\n")
                    setExecutable(true, true)
                }
                helper = askPassFile
                commandEnvironment["GIT_ASKPASS"] = "/workspace/${askPassFile.name}"
                commandEnvironment["GIT_USERNAME"] = "x-access-token"
                commandEnvironment["KUBEDROID_GIT_TOKEN"] = token
            }
            val shellCommand = (listOf("git") + mappedArguments).joinToString(" ", prefix = "cd /workspace && ") { shellQuote(it) }
            val result = commands.run(shellCommand, directory, commandEnvironment)
            GitResult(result.success, redact(result.output, token))
        } catch (failure: Exception) {
            GitResult(false, redact(failure.message ?: "Git command failed", token))
        } finally {
            helper?.delete()
        }
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun redact(value: String, token: String?): String = value
        .replace(Regex("https?://[^\\s/@]+:[^\\s/@]+@"), "https://[redacted]@")
        .let { if (token.isNullOrBlank()) it else it.replace(token, "[redacted]") }
}
