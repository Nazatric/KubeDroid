package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gate: OAuth/login URL detector for the floating open-URL chip. */
class UrlDetectorTest {

    @Test
    fun `finds the last url in device-flow output`() {
        val text = """
            Open this URL in your browser:
            https://opencode.ai/auth/device?code=ABCD-EFGH
            waiting for approval...
        """.trimIndent()
        assertEquals("https://opencode.ai/auth/device?code=ABCD-EFGH", UrlDetector.findLast(text))
    }

    @Test
    fun `trailing sentence punctuation is not part of the url`() {
        assertEquals(
            "https://example.com/login",
            UrlDetector.findLast("Continue at https://example.com/login."),
        )
        assertEquals(
            "https://example.com/cb?code=x",
            UrlDetector.findLast("(https://example.com/cb?code=x)"),
        )
    }

    @Test
    fun `www links gain the https scheme`() {
        assertEquals("https://www.opencode.ai/auth", UrlDetector.findLast("go www.opencode.ai/auth"))
    }

    @Test
    fun `loopback and port urls survive`() {
        assertEquals(
            "http://127.0.0.1:4096/callback",
            UrlDetector.findLast("listening on http://127.0.0.1:4096/callback"),
        )
    }

    @Test
    fun `no url means null`() {
        assertNull(UrlDetector.findLast("everything is fine"))
        assertNull(UrlDetector.findLast(""))
    }

    @Test
    fun `auth detection gates the login chip`() {
        assertTrue(UrlDetector.isAuthUrl("https://opencode.ai/auth/device?code=1"))
        assertTrue(UrlDetector.isAuthUrl("https://github.com/login/oauth/authorize?x=1"))
        assertTrue(UrlDetector.isAuthUrl("http://127.0.0.1:8080/device"))
        assertFalse(UrlDetector.isAuthUrl("https://opencode.ai/docs/keybinds"))
    }

    @Test
    fun `findAll keeps order and drops duplicates`() {
        val found = UrlDetector.findAll("a https://x.dev/1 b https://x.dev/1 c https://y.dev/2")
        assertEquals(listOf("https://x.dev/1", "https://y.dev/2"), found)
    }
}
