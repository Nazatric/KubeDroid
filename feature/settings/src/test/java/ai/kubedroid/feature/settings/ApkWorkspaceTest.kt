package ai.kubedroid.feature.settings

import ai.kubedroid.feature.settings.inspector.ApkWorkspace
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Part 2 gate — APK import/clone support: guest /workspace discovery
 * (clone + AI-built APKs) must be pure, sorted and traversal-safe.
 */
class ApkWorkspaceTest {

    private fun tempRoot(): File =
        Files.createTempDirectory("kd-workspace-").toFile().also { it.deleteOnExit() }

    @Test
    fun guestApkDirIsWorkspaceApksUnderTheRootfs() {
        val root = tempRoot()
        assertEquals(File(root, "workspace/apks"), ApkWorkspace.guestApkDir(root))
    }

    @Test
    fun discoverListsApksSortedWithSlashPathsDepthCapped() {
        val root = tempRoot()
        val ws = File(root, "workspace")
        File(ws, "apks").mkdirs()
        File(ws, "build/nested/deep").mkdirs()
        File(ws, "apks/b.apk").writeText("x")
        File(ws, "apks/a.apk").writeText("x")
        File(ws, "notes.txt").writeText("x")
        File(ws, "build/nested/deep/tool.apk").writeText("x")
        File(ws, "build/nested/deep/other.apk").writeText("x")
        assertEquals(
            listOf(
                "apks/a.apk",
                "apks/b.apk",
                "build/nested/deep/other.apk",
                "build/nested/deep/tool.apk",
            ),
            ApkWorkspace.discover(root),
        )
    }

    @Test
    fun discoverOnAMissingWorkspaceIsEmpty() {
        assertEquals(emptyList<String>(), ApkWorkspace.discover(tempRoot()))
    }

    @Test
    fun discoverNeverReturnsParentTraversalPaths() {
        val root = tempRoot()
        File(root, "workspace").mkdirs()
        val out = ApkWorkspace.discover(root)
        assertTrue(out.none { it.contains("..") })
    }
}
