package dev.nazatric.kubedroid.core.runtime

import dev.nazatric.kubedroid.core.agent.GitCommandExecutor
import dev.nazatric.kubedroid.core.agent.GitResult
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GitWorktreeManagerTest {
    @Test fun addAndRemoveUseAppOwnedCanonicalPathsAndGitArgBoundaries() {
        val temp = TemporaryFolder().apply { create() }
        val repo = temp.newFolder("repo")
        val root = File(temp.root, "isolated")
        val calls = mutableListOf<List<String>>()
        val executor = GitCommandExecutor { args, directory, _ -> calls += args; GitResult(true, directory.path) }
        val manager = GitWorktreeManager(executor, root)
        val added = manager.add(repo, "review-1", "feature/review")
        assertTrue(added.success)
        assertEquals(listOf("worktree", "add", "-b", "feature/review", File(root, "review-1").canonicalPath, "HEAD"), calls.last())
        File(root, "review-1").mkdirs()
        assertTrue(manager.remove(repo, "review-1", force = true).success)
        assertEquals(listOf("worktree", "remove", "--force", File(root, "review-1").canonicalPath), calls.last())
        temp.delete()
    }

    @Test fun rejectsTraversalAndInvalidBranchNamesBeforeCallingGit() {
        val temp = TemporaryFolder().apply { create() }
        val repo = temp.newFolder("repo")
        var called = false
        val manager = GitWorktreeManager(GitCommandExecutor { _, _, _ -> called = true; GitResult(true, "ok") }, File(temp.root, "trees"))
        for (name in listOf("../escape", "", ".", "bad name")) {
            try { manager.add(repo, name, "main"); error("Expected invalid name") } catch (_: IllegalArgumentException) { }
        }
        try { manager.add(repo, "valid", "../main"); error("Expected invalid branch") } catch (_: IllegalArgumentException) { }
        assertFalse(called)
        temp.delete()
    }
}
