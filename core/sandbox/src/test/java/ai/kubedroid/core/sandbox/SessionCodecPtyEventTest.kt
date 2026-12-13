package ai.kubedroid.core.sandbox

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** PTY event framing: raw bytes round-trip; text view stays UTF-8. */
class SessionCodecPtyEventTest {

    @Test
    fun `binary pty chunk survives the wire intact`() {
        val chunk = byteArrayOf(0x1b.toByte(), '['.code.toByte(), '3'.code.toByte(), 'm'.code.toByte(), 0xFF.toByte(), 0x00)
        val line = "evt\tpty\tterm-1\t${SessionCodec.b64(chunk)}"
        val parsed = SessionCodec.parse(line) as SessionCodec.Event
        assertEquals("pty", parsed.kind)
        assertEquals("term-1", parsed.key)
        assertArrayEquals(chunk, parsed.bytes)
        // The UTF-8 view degrades gracefully but never throws.
        assertEquals(String(chunk, Charsets.UTF_8), parsed.data)
    }

    @Test
    fun `ptyexit keeps the code as text`() {
        val parsed = SessionCodec.parse("evt\tptyexit\tterm-2\t${SessionCodec.b64("-9")}") as SessionCodec.Event
        assertEquals("ptyexit", parsed.kind)
        assertEquals("-9", parsed.data)
    }

    @Test
    fun `unparsable frames return null not throws`() {
        assertNull(SessionCodec.parse("garbage"))
        assertNull(SessionCodec.parse("evt\tpty\tkey")) // too few fields
    }
}
