package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * IME → PTY byte contract for the hidden text field (device bug
 * 01:17–01:45: typing never reached OpenCode). Each case pins one
 * guarantee the on-device keyboard must uphold.
 */
class ImeInputReducerTest {

    @Test
    fun `committed text is forwarded as exact deltas and mirrored`() {
        val reducer = ImeInputReducer()
        assertEquals("h", reducer.onValueChange("h", composing = false))
        assertEquals("e", reducer.onValueChange("he", composing = false))
        assertEquals("llo", reducer.onValueChange("hello", composing = false))
        assertEquals("hello", reducer.sent)
    }

    @Test
    fun `backspace becomes DEL bytes`() {
        val reducer = ImeInputReducer()
        reducer.onValueChange("hello", composing = false)
        val payload = reducer.onValueChange("hell", composing = false)
        assertEquals("\u007f", payload)
        assertEquals("hell", reducer.sent)
        // Backspacing everything keeps emitting DEL, never stray text.
        assertEquals("\u007f\u007f\u007f\u007f", reducer.onValueChange("", composing = false))
        assertEquals("", reducer.sent)
    }

    @Test
    fun `open composition streams to the pty immediately`() {
        val reducer = ImeInputReducer()
        // Device03:36: composing must NOT park bytes in the IME bar.
        assertEquals("h", reducer.onValueChange("h", composing = true))
        assertEquals("e", reducer.onValueChange("he", composing = true))
        // The commit only adds the not-yet-typed tail — never a re-send
        // of what already streamed (no double type).
        assertEquals("llo", reducer.onValueChange("hello", composing = false))
        assertEquals("hello", reducer.sent)
    }

    @Test
    fun `newline commits arrive as carriage return`() {
        val reducer = ImeInputReducer()
        val payload = reducer.onValueChange("line\n", composing = false)
        assertEquals("line\r", payload)
    }

    @Test
    fun `suggestion replacement repairs via longest common prefix`() {
        val reducer = ImeInputReducer()
        reducer.onValueChange("hte", composing = false)
        // Keyboard suggestion rewrites the word in place: undo what the
        // TUI already has (3 DELs), then send the corrected text.
        val payload = reducer.onValueChange("the", composing = false)
        assertEquals("\u007f\u007f\u007fthe", payload)
        assertEquals("the", reducer.sent)
    }

    @Test
    fun `buffer stays bounded after huge commits`() {
        val reducer = ImeInputReducer(maxBuffer = 50)
        val big = "x".repeat(400)
        val payload = reducer.onValueChange(big, composing = false)
        assertEquals(big, payload)
        assertTrue("sent=${reducer.sent.length}", reducer.sent.length <= 25)
        // And the mirror still diffs correctly after trimming.
        assertEquals("y", reducer.onValueChange(reducer.sent + "y", composing = false))
    }

    @Test
    fun `forget drops the mirror without emitting bytes`() {
        val reducer = ImeInputReducer()
        reducer.onValueChange("leftover text", composing = false)
        reducer.forget()
        assertEquals("", reducer.sent)
        // The field is empty too — next keystroke starts clean, no
        // DEL-flood and no duplicate flush of the wiped text.
        assertTrue(reducer.onValueChange("", composing = false).isNullOrEmpty())
        assertEquals("x", reducer.onValueChange("x", composing = false))
    }
}
