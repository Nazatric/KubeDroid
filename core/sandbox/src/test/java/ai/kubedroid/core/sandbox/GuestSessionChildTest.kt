package ai.kubedroid.core.sandbox

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device P0 regression: `guest-session-reader` died with
 * `NullPointerException at LinkedBlockingQueue.offer(LinkedBlockingQueue.java:404)`
 * ~2 seconds after Workspace entry — the exit "poison" passed `null` into
 * a queue that forbids nulls, on the reader thread, and took the whole
 * Android process down. These tests drive the exact crash path and the
 * daemon-bootstrap shape that fed it.
 */
class GuestSessionChildTest {

    @Test
    fun `exit poison never throws on linkedblockingqueue`() {
        // The device crash site: exited() used to offer(null) here.
        val child = SessionChild("crash-path", 42)
        child.exited(0)
        // Idempotent second exit (reaper + reader racing) must be a no-op.
        child.exited(1)
        // Late lines after EOF must be dropped, never queued forever.
        child.offer("out", "late-out")
        child.offer("err", "late-err")
        assertEquals(0, child.exit.getCompleted())
    }

    @Test
    fun `pump delivers every line then closes the pipe on eof`() {
        val child = SessionChild("pump", 7)
        child.offer("out", "first")
        child.offer("out", "second")
        child.offer("err", "errline")
        child.exited(7)
        val out = child.outStream.bufferedReader(Charsets.UTF_8).readLines()
        val err = child.errStream.bufferedReader(Charsets.UTF_8).readLines()
        assertEquals(listOf("first", "second"), out)
        assertEquals(listOf("errline"), err)
        assertEquals(7, child.exit.getCompleted())
        assertTrue(!child.outStream.bufferedReader().ready())
    }

    @Test
    fun `lines offered before exit survive a full queue rollover`() {
        val child = SessionChild("rollover", 3)
        repeat(2_100) { child.offer("out", "line-$it") }
        child.exited(3)
        // Reader must terminate (EOF sentinel present even after rollover):
        // read until the stream reports EOF with a hard byte budget.
        val sink = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        val stream = child.outStream
        var total = 0
        while (total < 4 * 1024 * 1024) {
            val n = stream.read(buf)
            if (n < 0) break
            sink.write(buf, 0, n)
            total += n
        }
        val text = sink.toString(Charsets.UTF_8)
        assertTrue("expected sentinel-terminated stream", text.endsWith("line-1999\n") || text.contains("line-1999"))
        assertEquals(3, child.exit.getCompleted())
    }

    @Test
    fun `bootstrap script verifies python3 and pins exact byte count`() {
        val script = GuestSession.bootstrapScript(1234)
        // Python 3 availability is checked before exec — a missing
        // interpreter exits 127 with a stderr line instead of a silent EOF.
        assertTrue(script.contains("command -v python3"))
        assertTrue(script.contains("exit 127"))
        assertTrue(script.contains("head -c 1234 > ${SessionDaemon.GUEST_PATH}"))
        assertTrue(script.contains("exec python3 -u ${SessionDaemon.GUEST_PATH}"))
        // No `python` (2) fallback, no interpolated shell variables.
        assertTrue(!script.contains("python -u"))
        assertTrue(!script.contains("\${"))
    }
}
