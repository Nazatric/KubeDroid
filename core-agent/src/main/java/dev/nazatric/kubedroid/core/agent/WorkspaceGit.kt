package dev.nazatric.kubedroid.core.agent

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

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

    /** Stores a tracked-worktree snapshot under a private ref without changing the index or worktree. */
    fun checkpoint(directory: File, label: String = "KubeDroid checkpoint"): GitResult {
        require(label.isNotBlank() && label.length <= 80 && label.none { it == '\n' || it == '\r' || it == '\u0000' }) { "Use a short checkpoint name" }
        val created = run(listOf("stash", "create", label.trim()), directory)
        if (!created.success) return created
        val commit = created.message.trim().lineSequence().firstOrNull().orEmpty()
        if (commit.isBlank() || commit == "Done") return GitResult(true, "No tracked changes to checkpoint")
        require(commit.matches(Regex("[0-9a-fA-F]{40,64}"))) { "Git returned an invalid checkpoint id" }
        val ref = "refs/kubedroid/checkpoints/${System.currentTimeMillis()}-${checkpointCounter.incrementAndGet()}"
        val stored = run(listOf("update-ref", ref, commit), directory)
        return if (stored.success) GitResult(true, "Checkpoint saved: ${ref.substringAfterLast('/')}") else stored
    }

    fun checkpoints(directory: File): GitResult = run(
        listOf("for-each-ref", "--format=%(refname:short) %(objectname:short)", "refs/kubedroid/checkpoints"),
        directory,
    )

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
        val output = StringBuilder()
        val reader = Thread({
            runCatching {
                process.inputStream.bufferedReader().use { stream ->
                    val buffer = CharArray(4_096)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        synchronized(output) {
                            val remaining = MAX_OUTPUT - output.length
                            if (remaining > 0) output.append(buffer, 0, minOf(count, remaining))
                        }
                    }
                }
            }
        }, "kubedroid-git-output").apply { isDaemon = true; start() }
        val finished = try {
            process.waitFor(timeoutSeconds.coerceAtLeast(1), TimeUnit.SECONDS)
        } catch (interrupted: InterruptedException) {
            runCatching { process.destroyForcibly() }
            runCatching { process.waitFor(1, TimeUnit.SECONDS) }
            runCatching { process.inputStream.close() }
            runCatching { reader.join(1_000) }
            Thread.currentThread().interrupt()
            throw interrupted
        }
        if (!finished) {
            process.destroyForcibly()
            runCatching { process.waitFor(2, TimeUnit.SECONDS) }
            runCatching { reader.join(1_000) }
            return GitResult(false, "Git command timed out")
        }
        runCatching { reader.join(1_000) }
        val exitCode = process.exitValue()
        val captured = synchronized(output) { output.toString() }
        val safe = redact(captured.trim(), token)
        return GitResult(exitCode == 0, safe.ifBlank { if (exitCode == 0) "Done" else "Git command failed" })
    }

    private fun redact(value: String, token: String?): String = value
        .replace(Regex("https?://[^\\s/@]+:[^\\s/@]+@"), "https://[redacted]@")
        .let { if (token.isNullOrBlank()) it else it.replace(token, "[redacted]") }

    companion object {
        private const val MAX_OUTPUT = 64 * 1024
        private val checkpointCounter = AtomicLong()
    }
}

data class GitResult(val success: Boolean, val message: String)
