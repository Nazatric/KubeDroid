package ai.kubedroid.core.agentbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeStreamParserTest {

    @Test
    fun `system init emits Started with the session id`() {
        val parser = ClaudeStreamParser()
        val events = parser.parse(
            """{"type":"system","subtype":"init","session_id":"s-1","model":"sonnet"}""",
        )
        assertEquals(listOf<AgentEvent>(AgentEvent.Started("s-1")), events)
        assertEquals("s-1", parser.sessionId)
    }

    @Test
    fun `assistant text and thinking blocks map to feed events`() {
        val parser = ClaudeStreamParser()
        val events = parser.parse(
            """
            {"type":"assistant","message":{"content":[
              {"type":"thinking","thinking":"hmm"},
              {"type":"text","text":"hello"}
            ]}}
            """.trimIndent(),
        )
        assertEquals(2, events.size)
        val thinking = events[0] as AgentEvent.Thinking
        assertEquals("hmm", thinking.text)
        val text = events[1] as AgentEvent.TextDelta
        assertEquals("hello", text.text)
    }

    @Test
    fun `assistant tool_use maps to a running ToolCall`() {
        val parser = ClaudeStreamParser()
        val events = parser.parse(
            """
            {"type":"assistant","message":{"content":[
              {"type":"tool_use","id":"t1","name":"bash","input":{"command":"ls"}}
            ]}}
            """.trimIndent(),
        )
        val call = events.single() as AgentEvent.ToolCall
        assertEquals("t1", call.id)
        assertEquals("bash", call.name)
        assertEquals(AgentEvent.ToolCall.Status.RUNNING, call.status)
        assertTrue(call.inputJson.contains("ls"))
    }

    @Test
    fun `stream deltas map to incremental feed events`() {
        val parser = ClaudeStreamParser()
        val textEvents = parser.parse(
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"par"}}""",
        )
        assertEquals("par", (textEvents.single() as AgentEvent.TextDelta).text)
        val thinkEvents = parser.parse(
            """{"type":"content_block_delta","index":1,"delta":{"type":"thinking_delta","thinking":"why"}}""",
        )
        assertEquals("why", (thinkEvents.single() as AgentEvent.Thinking).text)
    }

    @Test
    fun `tool_result maps to ToolResult plus terminal ToolCall status`() {
        val parser = ClaudeStreamParser()
        parser.parse(
            """{"type":"assistant","message":{"content":[{"type":"tool_use","id":"t9","name":"edit","input":{}}]}}""",
        )
        val events = parser.parse(
            """
            {"type":"user","message":{"content":[
              {"type":"tool_result","tool_use_id":"t9","content":"done","is_error":false}
            ]}}
            """.trimIndent(),
        )
        val result = events[0] as AgentEvent.ToolResult
        assertEquals("t9", result.id)
        assertEquals("done", result.output)
        assertFalse(result.isError)
        val terminal = events[1] as AgentEvent.ToolCall
        assertEquals(AgentEvent.ToolCall.Status.OK, terminal.status)
    }

    @Test
    fun `result success emits Usage then Completed and flips sawCompletion`() {
        val parser = ClaudeStreamParser()
        val events = parser.parse(
            """
            {"type":"result","subtype":"success","session_id":"s-9",
             "usage":{"input_tokens":10,"output_tokens":5,"cache_read_input_tokens":2},
             "total_cost_usd":0.01}
            """.trimIndent(),
        )
        val usage = events[0] as AgentEvent.Usage
        assertEquals(12, usage.input)
        assertEquals(5, usage.output)
        assertEquals(0.01, usage.costUsd!!, 1e-9)
        assertEquals(AgentEvent.Completed("success"), events[1])
        assertTrue(parser.sawCompletion)
        assertEquals("s-9", parser.sessionId)
    }

    @Test
    fun `result error subtypes map to Failed with retry only for max turns`() {
        val parser = ClaudeStreamParser()
        val failed = parser.parse(
            """{"type":"result","subtype":"error_max_turns","result":"ran out"}""",
        ).single() as AgentEvent.Failed
        assertEquals("claude_error_max_turns", failed.code)
        assertTrue(failed.retryable)

        val auth = ClaudeStreamParser().parse(
            """{"type":"result","subtype":"error_during_execution","result":"boom"}""",
        ).single() as AgentEvent.Failed
        assertFalse(auth.retrying())
    }

    @Test
    fun `top-level error event maps to non-retryable Failed`() {
        val parser = ClaudeStreamParser()
        val event = parser.parse(
            """{"type":"error","error":{"type":"overloaded_error","message":"try later"}}""",
        ).single() as AgentEvent.Failed
        assertEquals("overloaded_error", event.code)
        assertEquals("try later", event.detail)
        assertFalse(event.retryable)
    }

    @Test
    fun `unparseable line surfaces a Failed instead of being dropped`() {
        val parser = ClaudeStreamParser()
        val event = parser.parse("this is not json").single() as AgentEvent.Failed
        assertEquals("claude_ndjson", event.code)
        assertFalse(event.retryable)
    }

    @Test
    fun `blank lines are ignored`() {
        val parser = ClaudeStreamParser()
        assertTrue(parser.parse("").isEmpty())
        assertTrue(parser.parse("   ").isEmpty())
    }
}

private fun AgentEvent.Failed.retrying(): Boolean = retryable
