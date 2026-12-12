package ai.kubedroid.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.4 (device `Code: Paste` + fake `Connected` in 3 s): the code
 * grammar must reject English words, accept the real device-code shapes,
 * extract codes from flow URLs, and never turn `auth list`'s exit 0 into
 * LOGIN_OK (the scripts' gates are asserted here as source contracts).
 */
class ProviderLoginStrictCodeTest {

    @Test
    fun `english words are never codes`() {
        assertNull(deviceCode("Paste"))
        assertNull(deviceCode("PASTE"))
        assertNull(deviceCode("paste"))
        assertNull(deviceCode("Code"))
        assertNull(deviceCode("LOGIN"))
        assertNull(deviceCode("TOKEN"))
        assertNull(deviceCode("here"))
    }

    @Test
    fun `real device codes are accepted`() {
        // GitHub style1234-5678
        assertEquals("1234-5678", deviceCode("1234-5678"))
        // Google agy style ABCD-EFGH
        assertEquals("ABCD-EFGH", deviceCode("ABCD-EFGH"))
        // codex lowercase style uppercased by the script grep
        assertEquals("AB12-CD34", deviceCode("AB12-CD34"))
        // bare token with digits (>= 6 chars)
        assertEquals("ABC123", deviceCode("ABC123"))
        // trailing punctuation from a terminal line is trimmed
        assertEquals("ABCD-1234", deviceCode("ABCD-1234,"))
    }

    @Test
    fun `bare tokens without digits are rejected`() {
        assertNull(deviceCode("ABCDEF")) // no digit
        assertNull(deviceCode("ABCD")) // too short for the bare rule
    }

    @Test
    fun `parseLoginLine drops Paste and keeps real codes`() {
        assertNull(parseLoginLine("CODE=Paste"))
        assertNull(parseLoginLine("Paste code here if prompted"))
        val good = parseLoginLine("CODE=1234-5678")
        assertNotNull(good)
        assertEquals("1234-5678", good?.code)
    }

    @Test
    fun `code is extracted from the flow URL query`() {
        val fromUrl = parseLoginLine("URL=https://example.com/device?user_code=ABCD-1234")
        assertNotNull(fromUrl)
        assertEquals("https://example.com/device?user_code=ABCD-1234", fromUrl?.url)
        assertEquals("ABCD-1234", fromUrl?.code)
        // GitHub's bare verification URL carries no code — URL only.
        val bare = parseLoginLine("URL=https://github.com/login/device")
        assertEquals("https://github.com/login/device", bare?.url)
        assertNull(bare?.code)
    }

    @Test
    fun `github access token line is captured`() {
        val update = parseLoginLine("ACCESS_TOKEN=ghp_abc123secret")
        assertNotNull(update)
        assertEquals("ghp_abc123secret", update?.token)
        assertNull(parseLoginLine("ACCESS_TOKEN="))
    }

    @Test
    fun `detail lines surface honest failures`() {
        val update = parseLoginLine("DETAIL=agy (Antigravity CLI) is not installed")
        assertEquals("agy (Antigravity CLI) is not installed", update?.detail)
    }

    @Test
    fun `opencode success gate is the credential file never auth list exit`() {
        val script = loginScript("opencode") ?: error("opencode script missing")
        assertTrue(script.contains("auth.json"))
        assertTrue(script.contains("keys | length > 0"))
        // The exit-0-only lie: `opencode auth list` must not gate success.
        assertTrue(!script.contains("if opencode auth list"))
        // Codes only via the strict hyphenated grep.
        assertTrue(script.contains("[A-Z0-9]{4,}-[A-Z0-9]{4,}"))
    }

    @Test
    fun `claude runs print-mode and gates on its credential file`() {
        val script = loginScript("anthropic") ?: error("claude script missing")
        assertTrue(script.contains("auth login --print"))
        assertTrue(script.contains("/root/.claude/.credentials.json"))
        // The old interactive `grep -i 'code[ :]'` that yielded "Paste".
        assertTrue(!script.contains("grep -i 'code[ :]'"))
    }

    @Test
    fun `gemini login feeds stdin from a fifo and installs nothing silently`() {
        val script = loginScript("gemini") ?: error("gemini script missing")
        assertTrue(script.contains("mkfifo /tmp/kd_login_in"))
        assertTrue(script.contains("agy login --no-browser < /tmp/kd_login_in"))
        assertTrue(script.contains("DETAIL=agy"))
        // honest missing-CLI path, no fabricated endpoint
        assertTrue(script.contains("is not installed"))
    }

    @Test
    fun `sign out removes exactly the credential each flow created`() {
        assertEquals("rm -f /root/.claude/.credentials.json", signOutScript("anthropic"))
        assertEquals("rm -f /root/.local/share/opencode/auth.json", signOutScript("opencode"))
        assertEquals("rm -f /root/.codex/auth.json", signOutScript("openai"))
        assertNull(signOutScript("github")) // host-side vault only
    }

    @Test
    fun `verify script checks real credential files`() {
        val script = accountVerifyScript()
        assertTrue(script.contains("/root/.local/share/opencode/auth.json"))
        assertTrue(script.contains("/root/.claude/.credentials.json"))
        assertTrue(script.contains("VERIFIED=opencode"))
    }
}
