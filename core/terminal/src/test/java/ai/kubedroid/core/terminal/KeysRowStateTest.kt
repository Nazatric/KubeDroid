package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysRowStateTest {

    private var clock = 1_000L
    private val state = KeysRowState(nowMs = { clock })

    @Test
    fun `first ctrl tap arms a one-shot`() {
        state.tapCtrl()
        assertTrue(state.ui.ctrlPending)
        assertFalse(state.ui.ctrlLocked)
    }

    @Test
    fun `second ctrl tap within the window locks`() {
        state.tapCtrl()
        clock += 120
        state.tapCtrl()
        assertTrue(state.ui.ctrlLocked)
        assertFalse(state.ui.ctrlPending)
    }

    @Test
    fun `tap on a locked modifier unlocks it`() {
        state.tapCtrl()
        clock += 100
        state.tapCtrl()
        clock += 100
        state.tapCtrl()
        assertFalse(state.ui.ctrlLocked)
        assertFalse(state.ui.ctrlPending)
    }

    @Test
    fun `slow second tap re-arms instead of locking`() {
        state.tapCtrl()
        clock += KeysRowState.DOUBLE_TAP_MS + 1
        state.tapCtrl()
        assertTrue(state.ui.ctrlPending)
        assertFalse(state.ui.ctrlLocked)
    }

    @Test
    fun `pending ctrl applies to one character then clears`() {
        state.tapCtrl()
        assertEquals("\u0003", state.pressChar('c'))
        assertFalse(state.ui.ctrlPending)
        assertEquals("x", state.pressChar('x'))
    }

    @Test
    fun `locked ctrl applies to every character`() {
        state.tapCtrl()
        clock += 80
        state.tapCtrl()
        assertEquals("\u001a", state.pressChar('z'))
        assertTrue(state.ui.ctrlLocked)
        assertEquals("\u0009", state.pressChar('i'))
    }

    @Test
    fun `alt one-shot prefixes escape`() {
        state.tapAlt()
        assertEquals("\u001bx", state.pressChar('x'))
        assertFalse(state.ui.altPending)
        assertEquals("x", state.pressChar('x'))
    }

    @Test
    fun `arrows honour modifiers and application cursor mode`() {
        assertEquals("\u001bOA", state.press(KeysRowKey.UP, applicationCursor = true))
        assertEquals("\u001b[A", state.press(KeysRowKey.UP, applicationCursor = false))
        state.tapCtrl()
        assertEquals("\u001b[1;5A", state.press(KeysRowKey.UP, applicationCursor = true))
        state.tapAlt()
        clock += 50
        state.tapAlt()
        assertEquals("\u001b[1;3B", state.press(KeysRowKey.DOWN, applicationCursor = false))
    }

    @Test
    fun `ctrl-alt arrow uses the seven modifier`() {
        state.tapCtrl()
        clock += 40
        state.tapCtrl()
        state.tapAlt()
        clock += 40
        state.tapAlt()
        assertEquals("\u001b[1;7C", state.press(KeysRowKey.RIGHT, applicationCursor = false))
    }

    @Test
    fun `enter adapts to modifiers`() {
        assertEquals("\r", state.press(KeysRowKey.ENTER))
        state.tapCtrl()
        assertEquals("\n", state.press(KeysRowKey.ENTER))
        assertFalse(state.ui.ctrlPending)
    }

    @Test
    fun `paste resolves to null for the caller's clipboard`() {
        state.tapCtrl()
        assertNull(state.press(KeysRowKey.PASTE))
        assertFalse(state.ui.ctrlPending)
    }

    @Test
    fun `dedicated keys are stable sequences`() {
        assertEquals("\u0003", state.press(KeysRowKey.CTRL_C))
        assertEquals("\u001b", state.press(KeysRowKey.ESC))
        assertEquals("\t", state.press(KeysRowKey.TAB))
        state.tapAlt()
        assertEquals("\u001b\u001b", state.press(KeysRowKey.ESC))
        assertFalse(state.ui.altPending)
    }
}
