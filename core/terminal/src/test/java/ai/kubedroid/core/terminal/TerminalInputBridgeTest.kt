package ai.kubedroid.core.terminal

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gate (Connect double-typing, device bug 00:12–00:16): the hidden IME
 * buffer must be clearable BEFORE a quick-bar command injects, and a
 * cleared buffer must never flush leftover text into the PTY afterwards.
 */
class TerminalInputBridgeTest {

    @Test
    fun `clearPendingInput wipes field and mirror without PTY bytes`() {
        val bridge = TerminalInputBridge()
        // IME had text in flight: mirror says "/connect" was delivered…
        val emitted = bridge.reducer.onValueChange("/connect", composing = false)
        assertEquals("/connect", emitted)
        bridge.imeValue = TextFieldValue(
            text = "/connect",
            selection = TextRange("/connect".length),
        )

        // …but the pill fires: wipe FIRST (nothing written to the PTY
        // by the wipe itself).
        bridge.clearPendingInput()
        assertEquals("", bridge.imeValue.text)
        assertEquals("", bridge.reducer.sent)

        // A later IME tick on the now-empty field emits NOTHING — the
        // leftover "/connect" can no longer double-type into the TUI
        // (empty payload is skipped by the canvas: no bytes on the wire).
        assertTrue(
            bridge.reducer.onValueChange("", composing = false).isNullOrEmpty(),
        )
    }

    @Test
    fun `a fresh injection after clearing is a single exact emission`() {
        val bridge = TerminalInputBridge()
        bridge.reducer.onValueChange("leftover", composing = false)
        bridge.clearPendingInput()

        // The Connect pill's sequence, written exactly once.
        val sequence = QuickBarKeys.slashCommand("connect")
        val afterInject = bridge.reducer.onValueChange(sequence, composing = false)
        assertEquals(sequence, afterInject)

        // The field mirror now tracks ONLY the injected command — no
        // stale prefix that would make the next keystroke repair-send
        // duplicates.
        assertEquals(sequence, bridge.reducer.sent)
        assertTrue(bridge.imeValue.text.isEmpty())
    }
}
