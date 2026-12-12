package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCodecTest {

    @Test
    fun `request frames id op and args on one line`() {
        val line = SessionCodec.request(7, SessionCodec.OP_EXEC, listOf(SessionCodec.b64("sh"), "0"))
        assertTrue(line.startsWith("req\t7\texec\t"))
        assertEquals(0, line.count { it == '\n' })
        assertEquals(4, line.split('\t').size)
    }

    @Test
    fun `reply round-trips payload with embedded tabs and newlines`() {
        val payload = "line one\nline\ttwo"
        val encoded = SessionCodec.b64(payload)
        val parsed = SessionCodec.parse("res\t42\t0\t$encoded")
        assertTrue(parsed is SessionCodec.Reply)
        parsed as SessionCodec.Reply
        assertEquals(42L, parsed.id)
        assertEquals(0, parsed.code)
        assertEquals(payload, parsed.payload)
    }

    @Test
    fun `event round-trips streamed child output`() {
        val data = SessionCodec.b64("{\"type\":\"assistant\"}")
        val parsed = SessionCodec.parse("evt\tout\tchild-1\t$data")
        assertTrue(parsed is SessionCodec.Event)
        parsed as SessionCodec.Event
        assertEquals("out", parsed.kind)
        assertEquals("child-1", parsed.key)
        assertEquals("{\"type\":\"assistant\"}", parsed.data)
    }

    @Test
    fun `unparsable lines are ignored instead of crashing the reader`() {
        assertNull(SessionCodec.parse(""))
        assertNull(SessionCodec.parse("garbage"))
        assertNull(SessionCodec.parse("res\tnotanumber\t0\tAA=="))
        assertNull(SessionCodec.parse("res\t1\tnotacode\tAA=="))
    }

    @Test
    fun `base64 args never contain the frame delimiter`() {
        val nasty = "tab\there\nnewline"
        val framed = SessionCodec.request(1, SessionCodec.OP_WRITE, listOf(SessionCodec.b64(nasty)))
        // Exactly 4 fields: req, id, op, one b64 arg — the payload cannot
        // split the frame.
        assertEquals(4, framed.split('\t').size)
        assertEquals(nasty, SessionCodec.unb64(framed.split('\t')[3]))
    }
}
