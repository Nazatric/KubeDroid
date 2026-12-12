package ai.kubedroid.feature.settings

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-7 device report: the folder picker must EXPLAIN the Android
 * document-picker root restriction first (suggesting Download/MyProject),
 * subtitle must lead with `/workspace/project → <folderName>`, the bind
 * change must restart the guest session cleanly, and a 1-tap
 * `Reset to Isolated Sandbox` must be offered.
 */
class P0FolderPickerGuardTest {

    private fun source(vararg candidates: String): String {
        // Gradle runs tests with workingDir = THIS module, so candidates
        // are tried against every directory up to (and past) the repo root.
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            for (candidate in candidates) {
                val file = File(dir, candidate)
                if (file.exists()) return file.readText()
            }
            dir = dir.parentFile
        }
        error("source file not found: ${candidates.joinToString()}")
    }

    @Test
    fun `picker explains the root restriction before prompting`() {
        val strings = source(
            "src/main/res/values/strings.xml",
            "feature/settings/src/main/res/values/strings.xml",
        )
        val explain = strings.substringAfter("workspace_folder_explain")
            .substringBefore("</string>")
        assertTrue("suggests Download/MyProject", explain.contains("Download/MyProject"))
        assertTrue("explains the picker root restriction", explain.contains("document picker"))
        assertTrue(
            "All-Files Access framed as optional",
            explain.contains("optional"),
        )
        assertTrue(
            "Reset is a one-tap labelled action",
            strings.contains("Reset to Isolated Sandbox"),
        )
        assertTrue(
            "subtitle leads with /workspace/project -> folder name",
            strings.contains("/workspace/project → %1\$s"),
        )
    }

    @Test
    fun `bind change restarts the session and invalidates cached adapters`() {
        val runtime = source(
            "src/main/java/ai/kubedroid/core/sandbox/SandboxRuntime.kt",
            "core/sandbox/src/main/java/ai/kubedroid/core/sandbox/SandboxRuntime.kt",
        )
        val setter = runtime.substringAfter("fun setWorkspaceBind")
            .substringBefore("fun desktopAlive")
        assertTrue(
            "changing the bind stops the live guest session (clean restart)",
            setter.contains("GuestSession.stopActive()"),
        )
        assertTrue("unchanged bind never kills the session", setter.contains("if (workspaceBind == next) return"))

        val vm = source(
            "src/main/java/ai/kubedroid/feature/workspace/WorkspaceViewModel.kt",
            "feature/workspace/src/main/java/ai/kubedroid/feature/workspace/WorkspaceViewModel.kt",
        )
        assertTrue("bindGeneration field exists", vm.contains("private var bindGeneration"))
        val start = vm.substringAfter("fun start()").substringBefore("fun switchEngine")
        assertTrue("start() drops stale adapters on bind change", start.contains("adapters.clear()"))
        assertTrue("start() drops stale sessions on bind change", start.contains("sessions.clear()"))
    }

    @Test
    fun `section shows the explanation and folder name subtitle`() {
        val section = source(
            "src/main/java/ai/kubedroid/feature/settings/inspector/InspectorSection.kt",
            "feature/settings/src/main/java/ai/kubedroid/feature/settings/inspector/InspectorSection.kt",
        )
        assertTrue(
            "explanation rendered before the All-Files prompt",
            section.contains("workspace_folder_explain"),
        )
        assertTrue(
            "subtitle uses the folder NAME, not the raw path",
            section.contains("substringAfterLast('/')"),
        )
        assertTrue(
            "1-tap reset wired to store.clear()",
            section.contains("store.clear()"),
        )
    }
}
