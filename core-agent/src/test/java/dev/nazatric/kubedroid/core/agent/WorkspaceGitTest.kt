package dev.nazatric.kubedroid.core.agent

import java.io.File
import java.nio.file.Files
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

    @Test fun rejectsNonHttpsCloneUrlsAndBlankCommits() {
        val root = Files.createTempDirectory("git-runner").toFile()
        try {
            val runner = WorkspaceGit()
            assertFalse(runCatching { runner.clone("ssh://host/repo", File(root, "repo")) }.isSuccess)
            assertFalse(runCatching { runner.commit(root, "  ") }.isSuccess)
        } finally { root.deleteRecursively() }
    }
}
