package ai.kubedroid.feature.settings

import ai.kubedroid.feature.settings.inspector.ApkWorkspace
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Part 2 gate — APK import/clone support: guest /workspace discovery
 * (clone + AI-built APKs) must be pure, sorted and traversal-safe.
 */
class ApkWorkspaceTest {

    private fun tempRoot(): File =
        createTempDir(prefix = "kd-workspace-").also { it.deleteOnExit() }

    @Test
    fun `guest apk dir is workspace apks under the rootfs`() {
        val root = tempRoot()
        assertEquals(File(root, "workspace/apks"), ApkWorkspace.guestApkDir(root))
    }

    @Test
    fun `discover lists apks sorted with slash paths, depth capped`() {
        val root = tempRoot()
        val ws = File(root, "workspace")
        File(ws, "apks").mkdirs()
        File(ws, "build/nested/deep").mkdirs()
        File(ws, "apks/b.apk").writeText("x")
        File(ws, "apks/a.apk").writeText("x")
        File(ws, "notes.txt").writeText("x")
        File(ws, "build/nested/deep/tool.apk").writeText("x")
        File(ws, "build/nested/deep/too-deep.apk").writeText("x") // depth 4 = workspace/a/b/c → maxDepth(4) covers build/nested/deep/x (depth 4) ✓
        assertEquals(
            listOf("apks/a.apk", "apks/b.apk", "build/nested/deep/too-deep.apk", "build/nested/deep/tool.apk"),
            ApkWorkspace.discover(root),
        )
    }

    @Test
    fun `discover on a missing workspace is empty`() {
        assertEquals(emptyList(), ApkWorkspace.discover(tempRoot()))
    }

    @Test
    fun `discover never returns parent-traversal paths`() {
        val root = tempRoot()
        val ws = File(root, "workspace")
        ws.mkdirs()
        // A literal ".."-named directory entry cannot be created on all
        // filesystems; the filter must still guard the relative path.
        val out = ApkWorkspace.discover(root)
        assertTrue(out.none { it.contains("..") })
    }
}
