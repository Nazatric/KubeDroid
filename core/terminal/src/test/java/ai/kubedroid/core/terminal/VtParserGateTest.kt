package ai.kubedroid.core.terminal

import com.johnan.terminal.core.MouseTrackingMode
import com.johnan.terminal.core.TerminalEmulator
import com.johnan.terminal.core.TerminalScreenState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * VT fidelity gate against the pinned kmp terminal-core engine: OpenCode's
 * OpenTUI enables SGR 1006 mouse reporting, bracketed paste, and the
 * alternate screen — all three must be observable, and resize must reflow.
 */
class VtParserGateTest {

    private fun rowText(state: TerminalScreenState, row: Int): String =
        state.rows.getOrNull(row)
            ?.joinToString("") { it.char.toString() }
            ?.trimEnd()
            ?: ""

    @Test
    fun `sgr 1006 mouse reporting is tracked`() {
        val emu = TerminalEmulator()
        emu.processOutputSync("\u001b[?1006h\u001b[?1000h\u001b[?1002h")
        val state = emu.snapshotScreenState()
        assertTrue(state.sgrMouseModeEnabled)
        assertNotEquals(MouseTrackingMode.None, state.mouseTrackingMode)
    }

    @Test
    fun `DECSET 1049 + 1000 + 1006 expose live emulator flags`() {
        val emu = TerminalEmulator()
        assertFalse(emu.isAltScreen)
        assertFalse(emu.isMouseTrackingEnabled)
        assertFalse(emu.isSgrMouseEnabled)

        emu.processOutputSync("\u001b[?1049h\u001b[?1000h\u001b[?1006h")
        assertTrue("isAltScreen after ?1049h", emu.isAltScreen)
        assertTrue("isMouseTrackingEnabled after ?1000h", emu.isMouseTrackingEnabled)
        assertTrue("isSgrMouseEnabled after ?1006h", emu.isSgrMouseEnabled)
        assertTrue(emu.snapshotScreenState().isAltScreen)

        emu.processOutputSync("\u001b[?1049l\u001b[?1000l\u001b[?1006l")
        assertFalse(emu.isAltScreen)
        assertFalse(emu.isMouseTrackingEnabled)
        assertFalse(emu.isSgrMouseEnabled)
        assertFalse(emu.snapshotScreenState().isAltScreen)
    }

    @Test
    fun `button-event1002 and any-event1003 modes also count as tracking`() {
        val emu = TerminalEmulator()
        emu.processOutputSync("\u001b[?1002h")
        assertTrue(emu.isMouseTrackingEnabled)
        emu.processOutputSync("\u001b[?1002l\u001b[?1003h")
        assertTrue(emu.isMouseTrackingEnabled)
        emu.processOutputSync("\u001b[?1003l")
        assertFalse(emu.isMouseTrackingEnabled)
    }

    @Test
    fun `bracketed paste mode is tracked`() {
        val emu = TerminalEmulator()
        assertFalse(emu.snapshotScreenState().bracketedPasteModeEnabled)
        emu.processOutputSync("\u001b[?2004h")
        assertTrue(emu.snapshotScreenState().bracketedPasteModeEnabled)
        emu.processOutputSync("\u001b[?2004l")
        assertFalse(emu.snapshotScreenState().bracketedPasteModeEnabled)
    }

    @Test
    fun `alternate screen saves and restores the main buffer`() {
        val emu = TerminalEmulator()
        emu.processOutputSync("main-line\r\n")
        assertTrue(rowText(emu.snapshotScreenState(), 0).contains("main-line"))

        emu.processOutputSync("\u001b[?1049h")
        emu.processOutputSync("ALT-SCREEN")
        val alt = emu.snapshotScreenState()
        assertTrue(rowText(alt, 0).contains("ALT-SCREEN"))
        assertFalse(rowText(alt, 0).contains("main-line"))

        emu.processOutputSync("\u001b[?1049l")
        val back = emu.snapshotScreenState()
        assertFalse(rowText(back, 0).contains("ALT-SCREEN"))
        assertTrue(rowText(back, 0).contains("main-line"))
    }

    @Test
    fun `resize reflows the grid like tioCswinsz would`() {
        val emu = TerminalEmulator()
        emu.processOutputSync("0123456789")
        assertTrue(emu.resizeSync(30, 100))
        val state = emu.snapshotScreenState()
        assertEquals(30, state.terminalRows)
        assertEquals(100, state.cols)
        // content survives the reflow
        assertTrue(rowText(state, 0).contains("0123456789"))
    }

    @Test
    fun `truecolor sgr is parsed without error`() {
        val emu = TerminalEmulator()
        emu.processOutputSync("\u001b[38;2;255;128;0m\u001b[48;2;20;30;40mX\u001b[0m")
        val state = emu.snapshotScreenState()
        assertEquals("X", rowText(state, 0).trim())
    }

    @Test
    fun `window title osc is captured`() {
        val emu = TerminalEmulator()
        emu.processOutputSync("\u001b]0;OpenCode Session\u0007")
        // Title flows through the state flow; poll briefly for the update.
        val deadline = System.currentTimeMillis() + 1_000
        var seen: String? = null
        while (System.currentTimeMillis() < deadline && seen == null) {
            seen = emu.windowTitle.value
            if (seen == null) Thread.sleep(10)
        }
        assertEquals("OpenCode Session", seen)
    }
}
