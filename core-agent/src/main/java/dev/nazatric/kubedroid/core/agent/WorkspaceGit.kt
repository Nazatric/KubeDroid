package dev.nazatric.kubedroid.core.agent

import java.io.File
import java.util.concurrent.TimeUnit

/** Runs the device's installed git binary without putting credentials in remotes or config. */
fun interface GitCommandExecutor {
    fun execute(arguments: List<String>, directory: File, token: String?): GitResult
}

class WorkspaceGit(
    private val gitExecutable: String = "git",
    private val timeoutSeconds: Long = 120,
    private val commandExecutor: GitCommandExecutor? = null,
) {
    fun clone(repositoryUrl: String, destination: File, token: String? = null): GitResult {
        val uri = runCatching { java.net.URI(repositoryUrl) }.getOrNull()
        require(uri != null && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
            "Use an HTTPS repository link"
        }
        require(!destination.exists() || destination.listFiles().isNullOrEmpty()) { "Project folder is not empty" }
        destination.parentFile?.mkdirs()
        return run(listOf("clone", "--", repositoryUrl, destination.absolutePath), destination.parentFile, token)
    }

    fun initialize(directory: File) = run(listOf("init"), directory)
    fun status(directory: File, token: String? = null) = run(listOf("status", "--short", "--branch"), directory, token)
    fun diff(directory: File) = run(listOf("diff", "--"), directory)
    fun stagedDiff(directory: File) = run(listOf("diff", "--cached", "--"), directory)
    fun addAll(directory: File) = run(listOf("add", "--all"), directory)
    fun stage(directory: File, paths: List<String>): GitResult = run(pathCommand(listOf("add"), paths), directory)
    fun unstage(directory: File, paths: List<String>): GitResult = run(pathCommand(listOf("restore", "--staged"), paths), directory)
    fun unstageAll(directory: File): GitResult = run(listOf("restore", "--staged", "--", "."), directory)
    fun revert(directory: File, paths: List<String>): GitResult = run(pathCommand(listOf("restore"), paths), directory)
    fun revertAll(directory: File): GitResult = run(listOf("restore", "--worktree", "--", "."), directory)
    fun commit(directory: File, message: String): GitResult {
        require(message.isNotBlank() && message.length <= 200) { "Enter a short commit message" }
        return run(listOf("-c", "user.name=KubeDroid", "-c", "user.email=kubedroid@localhost", "commit", "-m", message), directory)
    }
    fun pull(directory: File, token: String? = null) = run(listOf("pull", "--ff-only"), directory, token)
    fun push(directory: File, token: String? = null) = run(listOf("push"), directory, token)

    private fun pathCommand(prefix: List<String>, paths: List<String>): List<String> {
        require(paths.isNotEmpty() && paths.all { it.isNotBlank() && '\u0000' !in it }) { "Choose at least one file" }
        return prefix + "--" + paths
    }

    private fun run(args: List<String>, directory: File, token: String? = null): GitResult {
        require(directory.isDirectory) { "Project folder is missing" }
        val command = listOf(gitExecutable) + args
        return try {
            commandExecutor?.let { return it.execute(args, directory, token) }
            val builder = ProcessBuilder(command).directory(directory).redirectErrorStream(true)
            builder.environment()["GIT_TERMINAL_PROMPT"] = "0"
            builder.environment()["GIT_CONFIG_COUNT"] = "1"
            builder.environment()["GIT_CONFIG_KEY_0"] = "credential.helper"
            builder.environment()["GIT_CONFIG_VALUE_0"] = ""
            if (!token.isNullOrBlank()) {
                val helper = File(directory.parentFile, ".git-askpass-${System.nanoTime()}.sh")
                helper.writeText("""#!/system/bin/sh
case "${'$'}1" in *sername*) printf '%s\n' "${'$'}GIT_USERNAME" ;; *) printf '%s\n' "${'$'}KUBEDROID_GIT_TOKEN" ;; esac
""")
                helper.setExecutable(true, true)
                builder.environment()["GIT_ASKPASS"] = helper.absolutePath
                builder.environment()["GIT_USERNAME"] = "x-access-token"
                builder.environment()["KUBEDROID_GIT_TOKEN"] = token
                builder.environment()["GIT_TERMINAL_PROMPT"] = "0"
                try {
                    collect(builder, token)
                } finally {
                    helper.delete()
                }
            } else collect(builder, null)
        } catch (error: Exception) {
            GitResult(false, redact(error.message ?: "Git command failed", token))
        }
    }

    private fun collect(builder: ProcessBuilder, token: String?): GitResult {
        val process = builder.start()
        val output = process.inputStream.bufferedReader().use { it.readText().take(MAX_OUTPUT) }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return GitResult(false, "Git command timed out")
        }
        val safe = redact(output.trim(), token)
        return GitResult(process.exitValue() == 0, safe.ifBlank { if (process.exitValue() == 0) "Done" else "Git command failed" })
    }

    private fun redact(value: String, token: String?): String = value
        .replace(Regex("https?://[^\\s/@]+:[^\\s/@]+@"), "https://[redacted]@")
        .let { if (token.isNullOrBlank()) it else it.replace(token, "[redacted]") }

    companion object { private const val MAX_OUTPUT = 64 * 1024 }
}

data class GitResult(val success: Boolean, val message: String)
