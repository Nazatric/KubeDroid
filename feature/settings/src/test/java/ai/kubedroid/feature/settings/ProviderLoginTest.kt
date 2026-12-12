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
    fun `scripts exist only for CLIs this build ships`() {
        assertNotNull("claude is installed in the sandbox", loginScript("anthropic"))
        assertNotNull("opencode is installed in the sandbox", loginScript("opencode"))
        assertNull("codex CLI is not in this build", loginScript("openai"))
        assertNull("antigravity CLI is not in this build", loginScript("gemini"))
        assertNull("copilot CLI is not in this build", loginScript("github"))
        assertNull("deepseek uses an API key", loginScript("deepseek"))
    }

    @Test
    fun `scripts are dollar free raw strings and poll auth status`() {
        val script = loginScript("anthropic")!!
        assertFalse("no shell expansion to escape in the Kotlin raw string",
            script.contains('$'))
        assertTrue(script.contains("claude auth login"))
        assertTrue(script.contains("claude auth status"))
        assertTrue(script.contains("LOGIN_OK"))
    }
}
