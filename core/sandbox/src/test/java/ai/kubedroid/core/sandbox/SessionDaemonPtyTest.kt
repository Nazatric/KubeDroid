package ai.kubedroid.core.sandbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-level gates for the embedded sessiond.py PTY channel: the Kotlin
 * raw-string constraints (no `$`, no triple quotes), the handler table,
 * and the fd-hygiene rule that keeps the protocol streams out of guests.
 */
class SessionDaemonPtyTest {

    private val source = SessionDaemon.SOURCE

    @Test
    fun `raw string constraints hold`() {
        assertFalse("no dollar interpolation", source.contains("$"))
        assertFalse("no triple quotes", source.contains("\"\"\""))
    }

    @Test
    fun `pty ops are wired into the handler table`() {
        for (op in listOf("pty_spawn", "pty_write", "pty_resize", "pty_signal", "pty_close")) {
            assertTrue("HANDLERS registers $op", source.contains("\"$op\":"))
            assertTrue("$op implemented", source.contains("def op_$op("))
        }
    }

    @Test
    fun `pty children get a controlling terminal`() {
        assertTrue("pty.fork gives setsid + ctty", source.contains("pty.fork()"))
        assertTrue("TIOCSWINSZ on spawn", source.contains("termios.TIOCSWINSZ"))
        assertTrue("window size pack", source.contains("struct.pack(\"HHHH\""))
    }

    @Test
    fun `guest children never inherit protocol or store fds`() {
        assertTrue(
            "closerange in the forked child before exec",
            source.contains("os.closerange(3, 4096)"),
        )
        // The close must sit in the child branch (after pid == 0), before exec.
        val childBranch = source.substringAfter("if pid == 0:")
        val execAt = childBranch.indexOf("os.execvpe")
        val closeAt = childBranch.indexOf("os.closerange")
        assertTrue("closerange precedes exec", closeAt in 0 until execAt)
    }

    @Test
    fun `pty events are binary framed`() {
        assertTrue("pty event kind", source.contains("evt(\"pty\", name, data)"))
        assertTrue("ptyexit event kind", source.contains("evt(\"ptyexit\", name, str(code))"))
        assertTrue("kill_all covers pty children", source.contains("PTY.items()") || source.contains("PTY.values()"))
    }
}
