package ai.kubedroid.feature.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-6 contract: Providers & Auth must expose THREE sections —
 * No-Login Free Mode (OpenCode Free Models toggle, ON by default),
 * Account Logins (all five browser/device-code rows, each showing its
 * Sign in and API-key controls SIDE BY SIDE), and API Keys (the
 * named multi-profile rows including GitHub).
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
    fun `all five account rows exist with sign in and api key side by side`() {
        for (row in listOf("account_claude", "account_opencode", "account_google", "account_github", "account_openai")) {
            assertTrue("missing account row $row", settingsScreen.contains("R.string.$row"))
        }
        val rowBody = settingsScreen.substringAfter("private fun AccountLoginRow")
            .substringBefore("private fun LoginFlowPanel")
        assertTrue("Sign in control in the row", rowBody.contains("R.string.account_sign_in"))
        assertTrue(
            "API-key control in the SAME row (GitHub pair never split)",
            rowBody.contains("R.string.account_api_key"),
        )
        assertTrue("Connected badge in the row", rowBody.contains("R.string.account_connected"))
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
