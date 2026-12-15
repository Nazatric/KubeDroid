package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gate (auto-boot, device bug 00:00): every spawned PTY shell must see
 * the live X11 desktop - `No DISPLAY / WAYLAND_DISPLAY /
 * XDG_CURRENT_DESKTOP set` must be impossible on a cold launch.
 */
class TerminalTabsEnvTest {

    @Test
    fun `every tab pty exports the live desktop environment`() {
        val env = TerminalTabs.ttyEnv
        assertEquals(":1", env["DISPLAY"])
        assertEquals("Openbox", env["XDG_CURRENT_DESKTOP"])
        // Existing contract kept intact.
        assertEquals("xterm-256color", env["TERM"])
        assertEquals("truecolor", env["COLORTERM"])
        assertTrue(env.getValue("PATH").isNotEmpty())
        assertEquals("/root", env["HOME"])
    }
}
