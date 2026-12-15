package ai.kubedroid.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Part 2 gate — GitHub auth parsing: the device-code and status lines
 * that the 1-tap login flow depends on (raw `gh` CLI output, never
 * guessed formats).
 */
class GitHubAuthTest {

    @Test
    fun deviceCodeLineParsesWithA44Group() {
        val out = """
            ! First copy your one-time code: AB12-CD34
            Press Enter to open github.com in your browser
        """.trimIndent()
        assertEquals("AB12-CD34", GitHubAuth.parseDeviceCode(out))
    }

    @Test
    fun deviceCodeWithoutACodeIsNull() {
        assertNull(GitHubAuth.parseDeviceCode("error: something else entirely"))
    }

    @Test
    fun loggedInStatusLineParsesTheAccountName() {
        val line = "Logged in to github.com account kubedroid-dev (GITHUB_TOKEN)"
        val account = GitHubAuth.parseStatus(line, exitCode = 0L)
        assertEquals(GitHubAuth.Status.AUTHED, account.status)
        assertEquals("kubedroid-dev", account.account)
    }

    @Test
    fun loggedOutStatusIsSignedOut() {
        val out = GitHubAuth.parseStatus(
            "You are not logged into any GitHub hosts. To log in, run: gh auth login",
            0L,
        )
        assertEquals(GitHubAuth.Status.SIGNED_OUT, out.status)
        val failed = GitHubAuth.parseStatus("Logged in to github.com account someone", 1L)
        assertEquals(GitHubAuth.Status.SIGNED_OUT, failed.status)
    }
}
