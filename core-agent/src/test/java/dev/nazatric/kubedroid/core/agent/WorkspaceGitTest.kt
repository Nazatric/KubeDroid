package dev.nazatric.kubedroid.core.agent

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceGitTest {
    @Test fun runsGitCommandsInProjectAndKeepsTokensOutOfErrorText() {
        val root = Files.createTempDirectory("git-runner").toFile()
        try {
            val executable = File(root, "fake-git").apply {
                writeText("#!/bin/sh\nprintf '%s\\n' \"${'$'}*\"\n")
                setExecutable(true)
            }
            val project = File(root, "project").apply { mkdir() }
            val runner = WorkspaceGit(executable.absolutePath)
            val result = runner.status(project)
            assertTrue(result.success)
            assertTrue(result.message.contains("status --short --branch"))
            assertFalse(result.message.contains("secret-token"))
        } finally { root.deleteRecursively() }
    }

    @Test fun processRunnerEnforcesTimeoutWithoutBlockingOnOutput() {
        val root = Files.createTempDirectory("git-timeout").toFile()
        try {
            val executable = File(root, "slow-git").apply {
                writeText("#!/bin/sh\necho started\nexec sleep 5\n")
                setExecutable(true)
            }
            val started = System.nanoTime()
            val result = WorkspaceGit(executable.absolutePath, timeoutSeconds = 1).status(root)
            val elapsedMillis = (System.nanoTime() - started) / 1_000_000
            assertFalse(result.success)
            assertEquals("Git command timed out", result.message)
            assertTrue("Git timeout was not enforced: ${'$'}elapsedMillis ms", elapsedMillis < 4_000)
        } finally { root.deleteRecursively() }
    }

    @Test fun stageUnstageRevertAndStagedDiffUsePathSafeGitArguments() {
        val root = Files.createTempDirectory("git-ops").toFile()
        try {
            val captured = mutableListOf<List<String>>()
            val runner = WorkspaceGit(commandExecutor = GitCommandExecutor { args, _, _ -> captured += args; GitResult(true, "ok") })
            runner.stage(root, listOf("src/Main.kt"))
            runner.unstage(root, listOf("src/Main.kt"))
            runner.revert(root, listOf("src/Main.kt"))
            runner.stagedDiff(root)
            assertTrue(captured[0].containsAll(listOf("add", "--", "src/Main.kt")))
            assertTrue(captured[1].containsAll(listOf("restore", "--staged", "--", "src/Main.kt")))
            assertTrue(captured[2].containsAll(listOf("restore", "--", "src/Main.kt")))
            assertTrue(captured[3].containsAll(listOf("diff", "--cached", "--")))
            assertFalse(runCatching { runner.stage(root, emptyList()) }.isSuccess)
        } finally { root.deleteRecursively() }
    }

    @Test fun checkpointStoresTrackedSnapshotUnderPrivateRefWithoutChangingWorktree() {
        val root = Files.createTempDirectory("git-checkpoint").toFile()
        try {
            val captured = mutableListOf<List<String>>()
            val runner = WorkspaceGit(commandExecutor = GitCommandExecutor { args, _, _ ->
                captured += args
                if (args.take(2) == listOf("stash", "create")) GitResult(true, "a".repeat(40)) else GitResult(true, "ok")
            })
            val result = runner.checkpoint(root, "Before edits")
            assertTrue(result.success)
            assertTrue(result.message.startsWith("Checkpoint saved:"))
            assertEquals("stash", captured[0][0])
            assertEquals("create", captured[0][1])
            assertEquals("update-ref", captured[1][0])
            assertTrue(captured[1][1].startsWith("refs/kubedroid/checkpoints/"))
            assertFalse(captured.flatten().any { it in setOf("reset", "clean", "restore") })
            assertFalse(runCatching { runner.checkpoint(root, "bad\nname") }.isSuccess)
        } finally { root.deleteRecursively() }
    }

    @Test fun rejectsNonHttpsCloneUrlsAndBlankCommits() {
        val root = Files.createTempDirectory("git-runner").toFile()
        try {
            val runner = WorkspaceGit()
            assertFalse(runCatching { runner.clone("ssh://host/repo", File(root, "repo")) }.isSuccess)
            assertFalse(runCatching { runner.commit(root, "  ") }.isSuccess)
        } finally { root.deleteRecursively() }
    }
}
