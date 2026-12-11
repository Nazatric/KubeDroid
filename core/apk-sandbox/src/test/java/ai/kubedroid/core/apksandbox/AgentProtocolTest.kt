package ai.kubedroid.core.apksandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentProtocolTest {

    @Test
    fun `request round-trips preserve every field`() {
        val requests = listOf(
            AgentProtocol.Request.Snapshot("1"),
            AgentProtocol.Request.SnapshotDiff("2"),
            AgentProtocol.Request.Tap("3", 120, 456),
            AgentProtocol.Request.Swipe("4", 1, 2, 3, 4, durationMs = 750),
            AgentProtocol.Request.Type("5", "héllo \"world\"\nline2"),
            AgentProtocol.Request.Key("6", keyCode = 66, metaState = 2),
            AgentProtocol.Request.Screenshot("7", maxWidth = 640),
            AgentProtocol.Request.Status("8"),
        )
        for (original in requests) {
            val decoded = AgentProtocol.decodeRequest(AgentProtocol.encodeRequest(original))
            assertEquals(original, decoded)
        }
    }

    @Test
    fun `response round-trips preserve payload and errors`() {
        val ok = AgentProtocol.Response.Ok("1", "{\"header\":\"activity a\"}")
        val err = AgentProtocol.Response.Error("2", "boom")
        assertEquals(ok, AgentProtocol.decodeResponse(AgentProtocol.encodeResponse(ok)))
        assertEquals(err, AgentProtocol.decodeResponse(AgentProtocol.encodeResponse(err)))
    }

    @Test
    fun `decode rejects unknown request types instead of guessing`() {
        val thrown = runCatching {
            AgentProtocol.decodeRequest("""{"type":"LaunchMissiles","id":"1"}""")
        }
        assertTrue(thrown.isFailure)
    }

    @Test
    fun `json escapes keep one-line wire format`() {
        val encoded = AgentProtocol.encodeRequest(AgentProtocol.Request.Type("1", "a\nb\"c"))
        assertTrue("wire must stay a single line", '\n' !in encoded)
        val decoded = AgentProtocol.decodeRequest(encoded) as AgentProtocol.Request.Type
        assertEquals("a\nb\"c", decoded.text)
    }
}
