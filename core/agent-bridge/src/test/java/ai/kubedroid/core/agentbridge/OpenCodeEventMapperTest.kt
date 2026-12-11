package ai.kubedroid.core.agentbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeEventMapperTest {

    private fun frame(data: String, event: String? = null) = SseFrame(event, data, null)

    @Test
    fun `events for another session are dropped`() {
        val mapper = OpenCodeEventMapper()
        val events = mapper.map(
            frame("""{"type":"message.part.delta","properties":{"sessionID":"other","delta":"x"}}"""),
            sessionId = "mine",
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun `text delta appends incrementally`() {
        val mapper = OpenCodeEventMapper()
        val first = mapper.map(
            frame("""{"type":"message.part.delta","properties":{"sessionID":"s","part":{"id":"p1","type":"text"},"delta":"Hel"}}"""),
            sessionId = "s",
        )
        val second = mapper.map(
            frame("""{"type":"message.part.delta","properties":{"sessionID":"s","part":{"id":"p1","type":"text"},"delta":"lo"}}"""),
            sessionId = "s",
        )
        assertEquals("Hel", (first.single() as AgentEvent.TextDelta).text)
        assertEquals("lo", (second.single() as AgentEvent.TextDelta).text)
    }

    @Test
    fun `first snapshot emits full text once, duplicate snapshot is a no-op`() {
        val mapper = OpenCodeEventMapper()
        val first = mapper.map(
            frame("""{"type":"message.part.updated","properties":{"sessionID":"s","part":{"id":"p1","type":"text","text":"hello world"}}}"""),
            sessionId = "s",
        )
        assertEquals("hello world", (first.single() as AgentEvent.TextDelta).text)
        val dup = mapper.map(
            frame("""{"type":"message.part.updated","properties":{"sessionID":"s","part":{"id":"p1","type":"text","text":"hello world"}}}"""),
            sessionId = "s",
        )
        assertTrue("identical snapshot must not re-emit", dup.isEmpty())
    }

    @Test
    fun `snapshot after deltas emits only the missing suffix`() {
        val mapper = OpenCodeEventMapper()
        mapper.map(
            frame("""{"type":"message.part.delta","properties":{"sessionID":"s","part":{"id":"p1","type":"text"},"delta":"abc"}}"""),
            sessionId = "s",
        )
        val events = mapper.map(
            frame("""{"type":"message.part.updated","properties":{"sessionID":"s","part":{"id":"p1","type":"text","text":"abcdef"}}}"""),
            sessionId = "s",
        )
        assertEquals("def", (events.single() as AgentEvent.TextDelta).text)
    }

    @Test
    fun `thinking parts map to Thinking events`() {
        val mapper = OpenCodeEventMapper()
        val events = mapper.map(
            frame("""{"type":"message.part.updated","properties":{"sessionID":"s","part":{"id":"t1","type":"thinking","thinking":"pondering"}}}"""),
            sessionId = "s",
        )
        assertEquals("pondering", (events.single() as AgentEvent.Thinking).text)
    }

    @Test
    fun `tool part transitions emit ToolCall then terminal ToolResult`() {
        val mapper = OpenCodeEventMapper()
        val running = mapper.map(
            frame(
                """{"type":"message.part.updated","properties":{"sessionID":"s","part":{"id":"tool-1","type":"tool","tool":"bash","state":{"status":"running","input":{"command":"ls"}}}}}""",
            ),
            sessionId = "s",
        )
        val call = running.single() as AgentEvent.ToolCall
        assertEquals(AgentEvent.ToolCall.Status.RUNNING, call.status)
        assertEquals("bash", call.name)

        val done = mapper.map(
            frame(
                """{"type":"message.part.updated","properties":{"sessionID":"s","part":{"id":"tool-1","type":"tool","tool":"bash","state":{"status":"completed","output":"file.txt"}}}}""",
            ),
            sessionId = "s",
        )
        val terminal = done[0] as AgentEvent.ToolCall
        assertEquals(AgentEvent.ToolCall.Status.OK, terminal.status)
        val result = done[1] as AgentEvent.ToolResult
        assertEquals("file.txt", result.output.take(9))
        assertEquals(false, result.isError)
    }

    @Test
    fun `session idle closes the turn`() {
        val mapper = OpenCodeEventMapper()
        val events = mapper.map(
            frame("""{"type":"session.idle","properties":{"sessionID":"s"}}"""),
            sessionId = "s",
        )
        assertEquals(AgentEvent.Completed("idle"), events.single())
    }

    @Test
    fun `unknown event types are ignored not failed`() {
        val mapper = OpenCodeEventMapper()
        val events = mapper.map(
            frame("""{"type":"storage.write","properties":{"sessionID":"s"}}"""),
            sessionId = "s",
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun `failed events surface as retryable Failed`() {
        val mapper = OpenCodeEventMapper()
        val events = mapper.map(
            frame("""{"type":"message.failed","properties":{"sessionID":"s","error":"kaput"}}"""),
            sessionId = "s",
        )
        val failed = events.single() as AgentEvent.Failed
        assertEquals("message.failed", failed.code)
        assertTrue(failed.retryable)
    }

    @Test
    fun `garbage payloads are ignored without crashing`() {
        val mapper = OpenCodeEventMapper()
        assertTrue(mapper.map(frame("not json at all"), "s").isEmpty())
        assertTrue(mapper.map(frame("""{"type":42}"""), "s").isEmpty())
    }
}
