package ai.kubedroid.core.apksandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentProtocolTest {

    @Test
    fun `request round-trips preserve every field`() {
        val requests = listOf(
            AgentProtocol.Request("1", "snapshot"),
            AgentProtocol.Request("2", "diff"),
            AgentProtocol.Request("3", "tap", x = 120, y = 456),
            AgentProtocol.Request("4", "swipe", x1 = 1, y1 = 2, x2 = 3, y2 = 4, durationMs = 750),
            AgentProtocol.Request("5", "type", text = "héllo \"world\"\nline2"),
            AgentProtocol.Request("6", "key", keyCode = 66, metaState = 2),
            AgentProtocol.Request("7", "screenshot", maxWidth = 640),
            AgentProtocol.Request("8", "status"),
        )
        for (original in requests) {
            val decoded = AgentProtocol.decodeRequest(AgentProtocol.encodeRequest(original))
            assertEquals(original, decoded)
        }
    }

    @Test
    fun `response round-trips preserve payload and errors`() {
        val ok = AgentProtocol.ok("1", "{\"header\":\"activity a\"}")
        val err = AgentProtocol.error("2", "boom")
        assertEquals(ok, AgentProtocol.decodeResponse(AgentProtocol.encodeResponse(ok)))
        assertEquals(err, AgentProtocol.decodeResponse(AgentProtocol.encodeResponse(err)))
        assertTrue(ok.ok)
        assertFalse(err.ok)
        assertEquals("boom", err.message)
    }

    @Test
    fun `unknown fields are ignored for forward compatibility`() {
        val decoded = AgentProtocol.decodeRequest(
            """{"id":"1","op":"tap","x":5,"y":6,"future_field":true}""",
        )
        assertEquals("tap", decoded.op)
        assertEquals(5, decoded.x)
        assertEquals(6, decoded.y)
    }

    @Test
    fun `json escapes keep one-line wire format`() {
        val encoded = AgentProtocol.encodeRequest(
            AgentProtocol.Request("1", "type", text = "a\nb\"c"),
        )
        assertTrue("wire must stay a single line", '\n' !in encoded)
        val decoded = AgentProtocol.decodeRequest(encoded)
        assertEquals("a\nb\"c", decoded.text)
    }
}
