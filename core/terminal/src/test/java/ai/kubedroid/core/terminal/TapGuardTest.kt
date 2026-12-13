package ai.kubedroid.core.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tap-vs-copy separation (device 01:22: the reflex double-tap reached
 * OpenCode as a double-click → word selection → `Copied to clipboard`
 * instead of typing). Only the first tap per cell per window forwards.
 */
class TapGuardTest {

    @Test
    fun `first tap forwards`() {
        val guard = TapGuard(windowMs = 300)
        assertTrue(guard.forward(nowMs = 1_000, row = 5, col = 10))
    }

    @Test
    fun `reflex double tap on the same cell is suppressed`() {
        val guard = TapGuard(windowMs = 300)
        assertTrue(guard.forward(1_000, 5, 10))
        assertFalse(guard.forward(1_100, 5, 10))
        // A third rapid tap stays suppressed too (continuous tapping).
        assertFalse(guard.forward(1_200, 5, 10))
    }

    @Test
    fun `tap after the window forwards again`() {
        val guard = TapGuard(windowMs = 300)
        assertTrue(guard.forward(1_000, 5, 10))
        // Suppressed taps still slide the window (a rapid triple-tap
        // must collapse to one forwarded click, never two that the TUI
        // would read as a double-click → copy).
        assertFalse(guard.forward(1_250, 5, 10))
        assertFalse(guard.forward(1_400, 5, 10))
        // A real pause (>= window since the LAST tap) forwards again.
        assertTrue(guard.forward(1_750, 5, 10))
    }

    @Test
    fun `different cell within the window still forwards`() {
        val guard = TapGuard(windowMs = 300)
        assertTrue(guard.forward(1_000, 5, 10))
        // Moving fingers target different cells — those are real taps.
        assertTrue(guard.forward(1_050, 5, 11))
    }
}
