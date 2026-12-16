package ai.kubedroid.feature.settings

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device report bug 6 gate (settings):
 *  (a) the terminal theme chips never clip at 360dp — the chip row is
 *      horizontally scrollable and every label stays one untruncated
 *      line ("Catppuccin" was cut to "Catppucc");
 *  (b) the Antigravity card has a WORKING Install / Update action that
 *      opens a real terminal tab (never null/dead);
 *  (c) the OpenCode card exposes BOTH Update and Restart actions.
 * Source-level because Compose UI is not on the JVM test classpath —
 * same pattern as NotificationIconTest.
 */
class SettingsUiSourceGateTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("repo root (settings.gradle.kts) not found above ${System.getProperty("user.dir")}")
    }

    private fun source(path: String): String {
        val file = File(repoRoot(), path)
        assertTrue("missing $path", file.isFile)
        return file.readText()
    }

    /** First [window] chars after [anchor] (or a failure-able empty). */
    private fun String.after(anchor: String, window: Int = 700): String {
        val index = indexOf(anchor)
        assertTrue("anchor missing: $anchor", index >= 0)
        return substring(index, minOf(length, index + window))
    }

    @Test
    fun `theme chip row scrolls horizontally and labels never truncate`() {
        val screen = source(
            "feature/settings/src/main/java/ai/kubedroid/feature/settings/SettingsScreen.kt",
        )
        // The three chips live in ONE row — it must scroll, not clip.
        val themeRow = screen.after("appearance_theme_title")
        assertTrue(
            "theme row must be horizontally scrollable at 360dp",
            themeRow.contains(".horizontalScroll(rememberScrollState())"),
        )
        assertTrue(themeRow.contains("ThemeChip("))
        // Every label is single-line and soft-wrap-free inside ThemeChip.
        val chip = screen.after("private fun ThemeChip")
        assertTrue(chip.contains("maxLines = 1"))
        assertTrue(chip.contains("softWrap = false"))
        // The exact labels from the report must exist unmodified.
        val strings = source("feature/settings/src/main/res/values/strings.xml")
        assertTrue(strings.contains(">Pure OLED<"))
        assertTrue(strings.contains(">OpenCode Dark<"))
        assertTrue(strings.contains(">Catppuccin<"))
    }

    @Test
    fun `antigravity row has a working install update action`() {
        val agents = source(
            "feature/settings/src/main/java/ai/kubedroid/feature/settings/AgentsPage.kt",
        )
        val row = agents.after("name = \"Antigravity\"")
        assertTrue(
            "Antigravity must offer Install / Update",
            row.contains("agents_install_update"),
        )
        assertTrue(
            "the action must open a real terminal tab",
            row.contains("onOpenTab(TerminalTabKind.ANTIGRAVITY)"),
        )
        assertTrue(
            "never a dead card again",
            !row.contains("actionLabel = null"),
        )
    }

    @Test
    fun `opencode row exposes both update and restart`() {
        val agents = source(
            "feature/settings/src/main/java/ai/kubedroid/feature/settings/AgentsPage.kt",
        )
        val row = agents.after("name = \"OpenCode\"")
        assertTrue("Update action missing", row.contains("agents_update"))
        assertTrue(
            "Update must run visibly in a terminal tab",
            row.contains("TerminalTabKind.OPENCODE_UPDATE"),
        )
        assertTrue("Restart action missing", row.contains("agents_restart_opencode"))
        assertTrue(
            "Restart still relaunches through the spawn gate",
            row.contains("restartOpenCode"),
        )
    }

    @Test
    fun `settings strings carry the new update label`() {
        val strings = source("feature/settings/src/main/res/values/strings.xml")
        assertTrue(strings.contains("name=\"agents_update\""))
        assertTrue(strings.contains(">Update<"))
        assertTrue(strings.contains("name=\"agents_install_update\""))
    }

    @Test
    fun `agent actions land on a visible tab — settings closes and the flow survives`() {
        val screen = source(
            "feature/settings/src/main/java/ai/kubedroid/feature/settings/SettingsScreen.kt",
        )
        val body = screen.after("fun launchAgentTab", window = 2_500)
        assertTrue("tab must open through the shared gate", body.contains("openTabFlow("))
        // Report bug 6: Install / Update / Restart must be VISIBLE —
        // the overlay closes so the fresh tab is on screen at once.
        assertTrue(
            "launchAgentTab must return to the workspace (close settings)",
            body.contains("onBack()"),
        )
        // The flow must outlive this composition: a rememberCoroutineScope
        // here would cancel the gate mid-flight when onBack disposes it.
        assertTrue(
            "tab flows run on the process-wide scope",
            body.contains("TabOpenScope.scope.launch"),
        )
        assertTrue(
            "no composition-typed agent scope may remain",
            !body.contains("agentTabScope"),
        )
    }
}
