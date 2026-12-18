package dev.nazatric.kubedroid.core.runtime

import dev.nazatric.kubedroid.core.agent.GitCommandExecutor
import dev.nazatric.kubedroid.core.agent.GitResult
import java.io.File

/** Creates isolated Git worktrees beneath an explicit workspace-owned directory. */
class GitWorktreeManager(
    private val executor: GitCommandExecutor,
    private val worktreeRoot: File,
) {
    fun list(repository: File): GitResult = run(repository, listOf("worktree", "list", "--porcelain"))

    fun add(repository: File, name: String, branch: String, token: String? = null): GitResult {
        require(safeName(name) && safeBranch(branch)) { "Choose a simple worktree name and branch" }
        val root = worktreeRoot.canonicalFile
        if (!root.exists() && !root.mkdirs()) return GitResult(false, "Could not create worktree storage")
        val target = File(root, name).canonicalFile
        require(target.parentFile == root) { "Worktree path must stay inside app storage" }
        require(!target.exists()) { "A worktree already uses this name" }
        return run(repository, listOf("worktree", "add", "-b", branch, target.absolutePath, "HEAD"), token)
    }

    fun remove(repository: File, name: String, force: Boolean = false): GitResult {
        require(safeName(name)) { "Choose a simple worktree name" }
        val root = worktreeRoot.canonicalFile
        val target = File(root, name).canonicalFile
        require(target.parentFile == root) { "Worktree path must stay inside app storage" }
        require(target.isDirectory) { "Worktree was not found" }
        return run(repository, buildList {
            add("worktree"); add("remove"); if (force) add("--force"); add(target.absolutePath)
        })
    }

    private fun run(directory: File, args: List<String>, token: String? = null): GitResult {
        require(directory.isDirectory) { "Project folder is missing" }
        return executor.execute(args, directory, token)
    }

    private fun safeName(value: String) = value.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,47}")) && value !in setOf(".", "..")
    private fun safeBranch(value: String) = value.matches(Regex("[A-Za-z0-9][A-Za-z0-9._/-]{0,79}")) &&
        !value.startsWith("-") && !value.contains("..") && !value.endsWith("/") && !value.contains("//")
}
