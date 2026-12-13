package ai.kubedroid.core.terminal

import com.johnan.terminal.core.TerminalEmulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UrlTapTest {

    private fun emulatorWith(output: String): TerminalEmulator {
        val emulator = TerminalEmulator()
        emulator.processOutputSync(output)
        return emulator
    }

    @Test
    fun `printed url resolves by exact column`() {
        val emulator = emulatorWith("see https://example.com/a now\n")
        // "https://..." starts at col 4 — tap inside the URL resolves,
        // a tap on the surrounding prose does not.
        assertEquals("https://example.com/a", emulator.urlAt(0, 10))
        assertEquals("https://example.com/a", emulator.urlAt(0, 4))
        assertNull(emulator.urlAt(0, 1))
    }

    @Test
    fun `trailing sentence punctuation is trimmed`() {
        val emulator = emulatorWith("https://example.com/code=abc.\n")
        assertEquals("https://example.com/code=abc", emulator.urlAt(0, 5))
    }

    @Test
    fun `osc8 hyperlink wins over printed text`() {
        val emulator = emulatorWith(
            "\u001b]8;;https://osc.example/x\u0007Tap me\u001b]8;;\u0007\n",
        )
        // Cells 0..5 carry the hyperlink target regardless of glyphs.
        assertEquals("https://osc.example/x", emulator.urlAt(0, 0))
        assertEquals("https://osc.example/x", emulator.urlAt(0, 3))
        assertNull(emulator.urlAt(0, 8))
    }

    @Test
    fun `out of range rows and columns are null-safe`() {
        val emulator = emulatorWith("hi\n")
        assertNull(emulator.urlAt(99, 0))
        assertNull(emulator.urlAt(0, 999))
    }

    @Test
    fun `auth url visible on screen is found newest first`() {
        val emulator = emulatorWith(
            "noise\nvisit https://github.com/login/device\n",
        )
        assertEquals(
            "https://github.com/login/device",
            emulator.authUrlInScreen(),
        )
    }

    @Test
    fun `plain page url is not an auth url`() {
        val emulator = emulatorWith("docs at https://example.com/guide\n")
        assertNull(emulator.authUrlInScreen())
    }
}
