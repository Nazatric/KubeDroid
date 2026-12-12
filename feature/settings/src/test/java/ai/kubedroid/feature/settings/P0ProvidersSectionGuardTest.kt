package ai.kubedroid.feature.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-6 / P1.6-b4 contract: Providers & Auth must expose THREE sections —
 * No-Login Free Mode (OpenCode Free Models toggle, ON by default),
 * Account Logins (all five browser/device-code rows as ONE whole-row
 * tap target opening a dedicated provider auth page with full-width
 * ≥48dp Sign in + API key actions), and API Keys (the named
 * multi-profile rows including GitHub).
 */
class P0ProvidersSectionGuardTest {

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

    private val settingsScreen: String by lazy {
        source(
            "src/main/java/ai/kubedroid/feature/settings/SettingsScreen.kt",
            "feature/settings/src/main/java/ai/kubedroid/feature/settings/SettingsScreen.kt",
        )
    }

    @Test
    fun `providers page has the three mandated sections`() {
        assertTrue(settingsScreen.contains("R.string.section_free_mode"))
        assertTrue(settingsScreen.contains("R.string.section_account_logins"))
        assertTrue(settingsScreen.contains("R.string.section_api_keys"))
        // Free mode toggle reads the persisted setting (default ON).
        assertTrue(settingsScreen.contains("checked = settings.freeModeOnly"))
    }

    @Test
    fun `all five account rows open a dedicated provider auth page`() {
        for (row in listOf("account_claude", "account_opencode", "account_google", "account_github", "account_openai")) {
            assertTrue("missing account row $row", settingsScreen.contains("R.string.$row"))
        }
        val rowBody = settingsScreen.substringAfter("private fun AccountLoginRow")
            .substringBefore("private fun ProviderAuthContent")
        assertTrue("row is one whole tap target", rowBody.contains(".clickable(onClick = onClick)"))
        assertTrue("Connected badge in the row", rowBody.contains("R.string.account_connected"))
        assertTrue("chevron affordance on the row", rowBody.contains("chevron_right"))
        // P1.6-b4: BOTH controls live full-size on the dedicated page.
        val page = settingsScreen.substringAfter("private fun ProviderAuthContent")
            .substringBefore("private fun LoginFlowPanel")
        assertTrue("Sign in on the provider page", page.contains("R.string.account_sign_in"))
        assertTrue(
            "API-key on the provider page (GitHub pair never split)",
            page.contains("R.string.account_api_key"),
        )
        assertTrue("page actions are >=48dp", page.contains("heightIn(min = 48.dp)"))
        // GitHub account row is paired with the GitHub API key option.
        assertTrue(
            "github account row maps to GITHUB_API_KEY",
            settingsScreen.contains(
                """AccountRow(
        R.string.account_github,
        "github",
        providerOptions.first { it.key == VaultKeys.GITHUB_API_KEY },
    )""".trimIndent(),
            ),
        )
    }

    @Test
    fun `github api key row exists in the api keys section`() {
        assertTrue(settingsScreen.contains("ProviderOption(R.string.key_github, VaultKeys.GITHUB_API_KEY)"))
        val apiSection = settingsScreen.substringAfter("R.string.section_api_keys")
        assertTrue(
            "the API Keys section renders the providerOptions list (incl. GitHub)",
            apiSection.contains("(providerOptions + customProviderOption)"),
        )
        // The shared login panel powers both the dialog and the rows.
        assertTrue(settingsScreen.contains("LoginFlowPanel("))
        assertEquals(1, settingsScreen.split("private fun LoginFlowPanel").size - 1)
    }

    @Test
    fun `free mode default ships on`() {
        val data = source(
            "src/main/java/ai/kubedroid/core/data/Settings.kt",
            "core/data/src/main/java/ai/kubedroid/core/data/Settings.kt",
        )
        assertTrue(
            "FREE_MODE_ONLY must default to true (No-Login Free Mode ON)",
            data.contains("const val FREE_MODE_ONLY = true"),
        )
        // The workspace actually consumes the setting (was dead before).
        val workspace = source(
            "src/main/java/ai/kubedroid/feature/workspace/WorkspaceViewModel.kt",
            "feature/workspace/src/main/java/ai/kubedroid/feature/workspace/WorkspaceViewModel.kt",
        )
        assertTrue(
            "WorkspaceViewModel must feed freeModeOnly into the picker",
            workspace.contains("chat.setFreeModeOnly(settings.freeModeOnly)"),
        )
    }
}
