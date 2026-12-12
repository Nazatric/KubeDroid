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

    // ---- P1.6-b1: opencode v2.5.1 V2Event envelope (openapi.json@v2.5.1) ----

    @Test
    fun `v2 5 1 envelope streams text deltas from the data payload`() {
        val mapper = OpenCodeEventMapper()
        val events = mapper.map(
            frame(
                """{"id":"e","created":1,"type":"session.text.delta","location":"session","data":{"sessionID":"s","assistantMessageID":"m1","delta":"Hel"}}""",
            ),
            sessionId = "s",
        )
        assertEquals("Hel", (events.single() as AgentEvent.TextDelta).text)
    }

    @Test
    fun `v2 5 1 ended snapshot contributes only the missing suffix`() {
        val mapper = OpenCodeEventMapper()
        mapper.map(
            frame(
                """{"type":"session.text.delta","data":{"sessionID":"s","assistantMessageID":"m1","delta":"Hello"}}""",
            ),
            sessionId = "s",
        )
        val events = mapper.map(
            frame(
                """{"type":"session.text.ended","data":{"sessionID":"s","assistantMessageID":"m1","text":"Hello world"}}""",
            ),
            sessionId = "s",
        )
        assertEquals(" world", (events.single() as AgentEvent.TextDelta).text)
    }

    @Test
    fun `v2 5 1 reasoning delta maps to thinking not text`() {
        val mapper = OpenCodeEventMapper()
        val events = mapper.map(
            frame(
                """{"type":"session.reasoning.delta","data":{"sessionID":"s","assistantMessageID":"m1","delta":"pondering"}}""",
            ),
            sessionId = "s",
        )
        assertEquals("pondering", (events.single() as AgentEvent.Thinking).text)
    }

    @Test
    fun `execution failed surfaces once and the trailing idle is suppressed`() {
        val mapper = OpenCodeEventMapper()
        val failed = mapper.map(
            frame(
                """{"type":"session.execution.failed","data":{"sessionID":"s","error":{"type":"api","message":"boom"}}}""",
            ),
            sessionId = "s",
        )
        val card = failed.single() as AgentEvent.Failed
        assertEquals("session.execution.failed", card.code)
        assertTrue("exact server error text", card.detail.contains("boom"))
        val after = mapper.map(
            frame("""{"type":"session.idle","data":{"sessionID":"s"}}"""),
            sessionId = "s",
        )
        assertTrue("idle must not mask the failure as success", after.isEmpty())
    }

    @Test
    fun `v2 5 1 idle still closes a clean turn`() {
        val mapper = OpenCodeEventMapper()
        val events = mapper.map(
            frame("""{"type":"session.idle","data":{"sessionID":"s"}}"""),
            sessionId = "s",
        )
        assertEquals(AgentEvent.Completed("idle"), events.single())
    }

    @Test
    fun `tool lifecycle over the v2 5 1 wire renames from the content snapshot`() {
        val mapper = OpenCodeEventMapper()
        val called = mapper.map(
            frame(
                """{"type":"session.tool.called","data":{"sessionID":"s","id":"t1","input":{"command":"ls"}}}""",
            ),
            sessionId = "s",
        )
        val running = called.single() as AgentEvent.ToolCall
        assertEquals(AgentEvent.ToolCall.Status.RUNNING, running.status)

        // The tool NAME only ships in the content snapshot.
        val updated = mapper.map(
            frame(
                """{"type":"session.message.content.updated","data":{"sessionID":"s","content":[{"type":"tool","id":"t1","name":"bash","state":{"status":"running","input":{"command":"ls"}}}]}}""",
            ),
            sessionId = "s",
        )
        val renamed = updated.single() as AgentEvent.ToolCall
        assertEquals("bash", renamed.name)

        val ok = mapper.map(
            frame(
                """{"type":"session.tool.success","data":{"sessionID":"s","id":"t1","content":[{"type":"text","text":"file.txt"}]}}""",
            ),
            sessionId = "s",
        )
        assertEquals(AgentEvent.ToolCall.Status.OK, (ok[0] as AgentEvent.ToolCall).status)
        assertEquals("file.txt", (ok[1] as AgentEvent.ToolResult).output)
    }

    @Test
    fun `a failed tool never kills the turn - only execution failures do`() {
        val mapper = OpenCodeEventMapper()
        val failedTool = mapper.map(
            frame(
                """{"type":"session.tool.failed","data":{"sessionID":"s","id":"t2","error":{"message":"cmd blew up"}}}""",
            ),
            sessionId = "s",
        )
        assertTrue(failedTool.none { it is AgentEvent.Failed })
        val result = failedTool.filterIsInstance<AgentEvent.ToolResult>().single()
        assertTrue(result.isError)
        assertTrue(result.output.contains("cmd blew up"))
        // The turn can still end normally afterwards.
        val idle = mapper.map(
            frame("""{"type":"session.idle","data":{"sessionID":"s"}}"""),
            sessionId = "s",
        )
        assertEquals(AgentEvent.Completed("idle"), idle.single())
    }
}
