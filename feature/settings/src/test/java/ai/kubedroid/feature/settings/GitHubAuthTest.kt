package ai.kubedroid.feature.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Part 2 gate — GitHub auth parsing: the device-code and status lines
 * that the 1-tap login flow depends on (raw `gh` CLI output, never
 * guessed formats).
 */
class GitHubAuthTest {

    @Test
    fun `device code line parses with a 4-4 group`() {
        val out = """
            ! First copy your one-time code: AB12-CD34
            Press Enter to open github.com in your browser
        """.trimIndent()
        val (user, host) = parseDeviceCode(out)
        assertEquals("AB12-CD34", user)
        assertEquals("github.com", host)
    }

    @Test
    fun `device code without a code is null`() {
        assertNull(parseDeviceCode("error: something else entirely"))
    }

    @Test
    fun `logged-in status line parses the account name`() {
        val line = "Logged in to github.com account kubedroid-dev (GITHUB_TOKEN)"
        val account = parseStatus(line, exitCode = 0)
        assertEquals("kubedroid-dev", account)
    }

    @Test
    fun `logged-out status is null`() {
        assertNull(parseStatus("You are not logged into any GitHub hosts. To log in, run: gh auth login", 0))
        assertNull(parseStatus("Logged in to github.com account someone", 1))
    }
}
