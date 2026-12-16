package ai.kubedroid.core.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device report bug 2 gate — "Ask anything…" doesn't open the keyboard.
 * The OpenCode composer sits ~48–65% of the grid height, far above the
 * old bottom-quarter heuristic; the new policy opens for cursor-vicinity
 * taps, the strict bottom quarter, and any tap while mouse tracking is
 * OFF — and stays closed for away-from-cursor modal-list taps.
 */
class SmartImePolicyTest {

    @Test
    fun `tap at the cursor row opens the keyboard even mid-screen`() {
        // Prompt row (cursor12 of 24 = 50% height): |12 - 12| <= 2.
        assertTrue(
            TerminalLayout.shouldOpenIme(
                cursorRow = 12, tappedRow = 12, rows = 24, mouseTrackingOn = true,
            ),
        )
    }

    @Test
    fun `away-from-cursor list tap stays closed`() {
        // Device vector: cursor7, tap18, rows24, mouse on → closed.
        // |18 - 7| = 11 > 2 and18 is NOT strictly below rows*3/4 (18).
        assertFalse(
            TerminalLayout.shouldOpenIme(
                cursorRow = 7, tappedRow = 18, rows = 24, mouseTrackingOn = true,
            ),
        )
        // A modal-list row further from the cursor also stays closed.
        assertFalse(
            TerminalLayout.shouldOpenIme(
                cursorRow = 7, tappedRow = 10, rows = 24, mouseTrackingOn = true,
            ),
        )
    }

    @Test
    fun `two rows around the cursor still open`() {
        assertTrue(
            TerminalLayout.shouldOpenIme(
                cursorRow = 7, tappedRow = 9, rows = 24, mouseTrackingOn = true,
            ),
        )
        assertTrue(
            TerminalLayout.shouldOpenIme(
                cursorRow = 7, tappedRow = 5, rows = 24, mouseTrackingOn = true,
            ),
        )
        assertFalse(
            TerminalLayout.shouldOpenIme(
                cursorRow = 7, tappedRow = 10, rows = 24, mouseTrackingOn = true,
            ),
        )
    }

    @Test
    fun `strict bottom quarter opens`() {
        assertTrue(
            TerminalLayout.shouldOpenIme(
                cursorRow = 0, tappedRow = 23, rows = 24, mouseTrackingOn = true,
            ),
        )
        // Boundary row rows*3/4 = 18 alone is not enough (bug vector).
        assertFalse(
            TerminalLayout.shouldOpenIme(
                cursorRow = 0, tappedRow = 18, rows = 24, mouseTrackingOn = true,
            ),
        )
        assertTrue(
            TerminalLayout.shouldOpenIme(
                cursorRow = 0, tappedRow = 19, rows = 24, mouseTrackingOn = true,
            ),
        )
    }

    @Test
    fun `mouse tracking off always opens — keyboard is the input path`() {
        assertTrue(
            TerminalLayout.shouldOpenIme(
                cursorRow = 0, tappedRow = 12, rows = 24, mouseTrackingOn = false,
            ),
        )
        assertTrue(
            TerminalLayout.shouldOpenIme(
                cursorRow = 0, tappedRow = 0, rows = 24, mouseTrackingOn = false,
            ),
        )
    }

    @Test
    fun `degenerate grids never crash the policy`() {
        assertTrue(
            TerminalLayout.shouldOpenIme(
                cursorRow = 0, tappedRow = 0, rows = 0, mouseTrackingOn = true,
            ),
        )
    }
}
