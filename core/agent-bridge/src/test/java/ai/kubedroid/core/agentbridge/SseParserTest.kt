package ai.kubedroid.core.agentbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SseParserTest {

    @Test
    fun `blank line dispatches the accumulated frame and resets`() {
        val parser = SseParser()
        assertNull(parser.feed("event: message.part.delta"))
        assertNull(parser.feed("data: {\"a\":1}"))
        val frame = parser.feed("")
        assertEquals("message.part.delta", frame?.event)
        assertEquals("{\"a\":1}", frame?.data)
        assertNull(parser.feed(""))
    }

    @Test
    fun `multi-line data fields join with newline`() {
        val parser = SseParser()
        parser.feed("data: line1")
        parser.feed("data: line2")
        val frame = parser.feed("")
        assertEquals("line1\nline2", frame?.data)
    }

    @Test
    fun `value strips exactly one leading space`() {
        val parser = SseParser()
        parser.feed("data:  double spaced")
        val frame = parser.feed("")
        assertEquals(" double spaced", frame?.data)
    }

    @Test
    fun `comments are ignored`() {
        val parser = SseParser()
        assertNull(parser.feed(": keep-alive"))
        parser.feed("data: x")
        assertEquals("x", parser.feed("")?.data)
    }

    @Test
    fun `end flushes an unterminated frame`() {
        val parser = SseParser()
        parser.feed("data: tail")
        val frame = parser.end()
        assertEquals("tail", frame?.data)
        assertNull(parser.end())
    }

    @Test
    fun `bare field with empty value does not dispatch per SSE spec`() {
        val parser = SseParser()
        parser.feed("data")
        // Spec: an empty data buffer never dispatches a frame.
        assertNull(parser.feed(""))
        parser.feed("data: x")
        assertEquals("x", parser.feed("")?.data)
    }
}
