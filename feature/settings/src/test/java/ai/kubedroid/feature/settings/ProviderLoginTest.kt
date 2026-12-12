package ai.kubedroid.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase C1 account login: the streamed URL/code/status parser and the
 * per-provider script table (CLI-backed providers only — no dead
 * buttons for CLIs this sandbox build does not ship).
 */
class ProviderLoginTest {

    @Test
    fun `parses url code and terminal status lines`() {
        assertEquals(LoginUpdate(url = "https://claude.ai/activate"),
            parseLoginLine("URL=https://claude.ai/activate"))
        assertEquals(LoginUpdate(code = "ABCD-1234"),
            parseLoginLine("CODE=ABCD-1234"))
        assertEquals(LoginUpdate(ok = true), parseLoginLine("LOGIN_OK"))
        assertEquals(LoginUpdate(ok = false), parseLoginLine("LOGIN_FAIL"))
        assertNull(parseLoginLine("Starting browser flow…"))
        assertNull(parseLoginLine(""))
    }

    @Test
    fun `every account row has a real login flow`() {
        // P0-6: all five Account Logins rows stream a flow — no dead buttons.
        assertNotNull("claude is installed in the sandbox", loginScript("anthropic"))
        assertNotNull("opencode is installed in the sandbox", loginScript("opencode"))
        assertNotNull("github device flow is pure curl", loginScript("github"))
        assertNotNull("openai runs codex device-auth", loginScript("openai"))
        assertNotNull("gemini runs the agy CLI flow", loginScript("gemini"))
        assertNull("deepseek stays API-key only", loginScript("deepseek"))
        // Vault keys normalize to the same table (settings dialog path).
        assertEquals(loginScript("anthropic"), loginScript("anthropic_api_key"))
        assertEquals(loginScript("github"), loginScript("github_api_key"))
        assertEquals(loginScript("gemini"), loginScript("gemini_api_key"))
    }

    @Test
    fun `github script is the documented device flow`() {
        val script = loginScript("github")!!
        assertTrue(script.contains("https://github.com/login/device/code"))
        assertTrue(script.contains("https://github.com/login/oauth/access_token"))
        // gh CLI's public embedded OAuth client id (cli/cli authflow).
        assertTrue(script.contains("178c6fc778ccc68e1d6a"))
        assertTrue(script.contains("jq -r '.device_code"))
        assertTrue(script.contains("LOGIN_OK"))
    }

    @Test
    fun `openai and gemini scripts poll their real status checks`() {
        val openai = loginScript("openai")!!
        assertTrue(openai.contains("codex login --device-auth"))
        assertTrue(openai.contains("@openai/codex"))
        assertTrue(openai.contains("/root/.codex/auth.json"))
        val gemini = loginScript("gemini")!!
        assertTrue(gemini.contains("agy login --no-browser"))
        assertTrue(gemini.contains("agy login --status"))
        // Both must fail honestly when the CLI is absent.
        assertTrue(gemini.contains("command -v agy"))
        assertTrue(openai.contains("command -v codex"))
    }

    @Test
    fun `scripts are dollar free raw strings and gate on credential files`() {
        val script = loginScript("anthropic")!!
        assertFalse("no shell expansion to escape in the Kotlin raw string",
            script.contains('$'))
        assertTrue(script.contains("claude auth login"))
        // P1.4: success = real credentials on disk, never `auth status` /
        // `auth list` exit codes (device: fake Connected in 3 s).
        assertTrue(script.contains("/root/.claude/.credentials.json"))
        assertTrue(script.contains("LOGIN_OK"))
    }
}
