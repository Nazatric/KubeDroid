package dev.nazatric.kubedroid.core.agent

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWorkspaceTest {
    @Test fun createsListsAndEditsFilesInsideProjectsOnly() {
        val base = Files.createTempDirectory("workspace-test").toFile()
        try {
            val workspace = ProjectWorkspace(base)
            val project = workspace.create("Demo project")
            workspace.write(project.name, "src/main.kt", "fun main() = Unit")
            assertEquals(listOf("src/main.kt"), workspace.files(project.name).map { it.path })
            assertEquals("fun main() = Unit", workspace.read(project.name, "src/main.kt"))
            assertEquals("Kotlin", SourceLanguage.fromPath("src/main.kt"))
            assertThrows(IllegalArgumentException::class.java) { workspace.write(project.name, "../outside", "bad") }
            assertThrows(IllegalArgumentException::class.java) { workspace.write(project.name, ".git/config", "bad") }
        } finally { base.deleteRecursively() }
    }

    @Test fun rejectsUnsafeNamesAndDoesNotBrowseGitMetadata() {
        val base = Files.createTempDirectory("workspace-test").toFile()
        try {
            val workspace = ProjectWorkspace(base)
            assertThrows(IllegalArgumentException::class.java) { workspace.create("../escape") }
            val project = workspace.create("repo")
            File(project.directory, ".git").mkdirs()
            File(project.directory, ".git/config").writeText("secret")
            File(project.directory, ".kubedroid/worktrees/task").apply { mkdirs(); resolve("README.md").writeText("isolated") }
            File(project.directory, "README.md").writeText("Hello")
            assertEquals(listOf("README.md"), workspace.files("repo").map { it.path })
            assertFalse(workspace.project("missing") != null)
        } finally { base.deleteRecursively() }
    }

    @Test fun readsOnlyBoundedRootProjectInstructionsForMemoryInjection() {
        val base = Files.createTempDirectory("workspace-memory").toFile()
        try {
            val workspace = ProjectWorkspace(base)
            val project = workspace.create("memory")
            assertEquals(null, workspace.readAgentInstructions(project.name))
            File(project.directory, "AGENTS.md").writeText("Use Kotlin and run tests.")
            assertEquals("Use Kotlin and run tests.", workspace.readAgentInstructions(project.name))
            File(project.directory, "AGENTS.md").writeText("x".repeat(ProjectWorkspace.MAX_AGENT_INSTRUCTIONS_BYTES + 1))
            assertFalse(runCatching { workspace.readAgentInstructions(project.name) }.isSuccess)
        } finally { base.deleteRecursively() }
    }

    @Test fun languageHintsAreSafeAndPlainByDefault() {
        assertEquals("Python", SourceLanguage.fromPath("tools/build.PY"))
        assertEquals("Plain text", SourceLanguage.fromPath("README"))
    }
}
