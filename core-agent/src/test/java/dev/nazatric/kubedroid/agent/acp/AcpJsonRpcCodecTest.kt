package dev.nazatric.kubedroid.agent.acp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpJsonRpcCodecTest {
    private val codec = AcpJsonRpcCodec()
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun parsesHandshakeResponsesAndOptionalSessionModelsAndModes() {
        val initialize = codec.decodeLine("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":1,"serverInfo":{"name":"OpenCode","version":"1.0"}}}""")
        assertTrue(initialize is AcpInboundFrame.Response)
        val session = codec.decodeLine("""{"jsonrpc":"2.0","id":2,"result":{"sessionId":"s1","models":{"availableModels":[{"modelId":"m1","name":"Model"}],"currentModelId":"m1"},"modes":{"availableModes":[{"id":"ask","name":"Ask"}],"currentModeId":"ask"}}}""") as AcpInboundFrame.Response
        val description = codec.parseSessionDescription(session.result)!!
        assertEquals("s1", description.sessionId)
        assertEquals("m1", description.availableModels.single().id)
        assertEquals("ask", description.currentModeId)
    }

    @Test fun parsesAllStructuredSessionUpdatesAndPermissionRequests() {
        val sessionId = "s"
        val text = codec.parseNotificationEvents(codec.decodeLine("""{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"s","update":{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"hello"}}}}""") as AcpInboundFrame.Notification, sessionId).single()
        assertEquals(AcpEvent.TextChunk(sessionId, "hello"), text)

        val thought = event("agent_thought_chunk", "\"content\":\"thinking\"")
        assertEquals(AcpEvent.ThoughtChunk(sessionId, "thinking"), thought)
        val tool = event("tool_call_update", "\"toolCall\":{\"toolCallId\":\"t1\",\"title\":\"Read files\",\"status\":\"in_progress\"}") as AcpEvent.ToolCallUpdated
        assertEquals(AcpToolStatus.IN_PROGRESS, tool.toolCall.status)
        assertEquals("Read files", tool.toolCall.title)
        assertTrue(event("tool_call", "\"toolCallId\":\"t2\",\"title\":\"Search\"") is AcpEvent.ToolCallUpdated)
        assertTrue(event("plan", "\"entries\":[{\"content\":\"Step\",\"status\":\"in_progress\"}]") is AcpEvent.PlanUpdated)
        assertTrue(event("available_commands_update", "\"availableCommands\":[{\"name\":\"help\",\"description\":\"Help\"}]") is AcpEvent.CommandsUpdated)

        val request = codec.decodeLine("""{"jsonrpc":"2.0","id":"permission-1","method":"session/request_permission","params":{"sessionId":"s","toolCall":{"title":"Write file"},"options":[{"optionId":"allow","name":"Allow"}]}}""") as AcpInboundFrame.Request
        val permission = codec.parsePermissionRequest(request)!!
        assertEquals("permission-1", permission.requestId)
        assertEquals("Write file", permission.title)
        assertEquals("allow", permission.options.single().optionId)
    }

    @Test fun parsesRpcErrorsAndIgnoresBannerOrBlankLines() {
        val error = codec.decodeLine("""{"jsonrpc":"2.0","id":3,"error":{"code":-32601,"message":"Missing"}}""") as AcpInboundFrame.Response
        assertEquals(-32601, error.error?.code)
        assertTrue(codec.decodeLine("Welcome to the agent") is AcpInboundFrame.IgnoredNonJsonLine)
        assertTrue(codec.decodeLine("   ") is AcpInboundFrame.IgnoredNonJsonLine)
    }

    @Test fun encodesJsonRpcRequestsNotificationsAndClientResponses() {
        val initialize = json.parseToJsonElement(codec.encodeInitialize(1)).jsonObject
        assertEquals("2.0", initialize["jsonrpc"]!!.jsonPrimitive.content)
        assertEquals("initialize", initialize["method"]!!.jsonPrimitive.content)
        val session = json.parseToJsonElement(codec.encodeSessionNew(2, "/workspace")).jsonObject
        assertEquals("session/new", session["method"]!!.jsonPrimitive.content)
        val configured = json.parseToJsonElement(codec.encodeSessionNew(
            5, "/workspace", listOf(dev.nazatric.kubedroid.agent.mcp.McpServerConfig("files", command = "/usr/bin/mcp-files", args = listOf("--stdio"))),
        )).jsonObject
        val server = configured["params"]!!.jsonObject["mcpServers"]!!.jsonArray.single().jsonObject
        assertEquals("files", server["name"]!!.jsonPrimitive.content)
        assertEquals("/usr/bin/mcp-files", server["command"]!!.jsonPrimitive.content)
        val prompt = json.parseToJsonElement(codec.encodeSessionPrompt(3, "s", "Hi")).jsonObject
        assertEquals("session/prompt", prompt["method"]!!.jsonPrimitive.content)
        val cancel = json.parseToJsonElement(codec.encodeSessionCancel("s")).jsonObject
        assertEquals("session/cancel", cancel["method"]!!.jsonPrimitive.content)
        val permission = json.parseToJsonElement(codec.encodePermissionResponse(json.parseToJsonElement("7"), "yes")).jsonObject
        assertEquals("yes", permission["result"]!!.jsonObject["outcome"]!!.jsonObject["optionId"]!!.jsonPrimitive.content)
        val unsupported = json.parseToJsonElement(codec.encodeErrorResponse(json.parseToJsonElement("8"))).jsonObject
        assertEquals(-32601, unsupported["error"]!!.jsonObject["code"]!!.jsonPrimitive.content.toInt())
    }

    @Test fun parsesNestedAndAlternateUpdateShapesAndPromptResultContent() {
        val update = codec.parseSessionUpdate(json.parseToJsonElement(
            """{"sessionId":"s2","sessionUpdate":{"sessionUpdate":"agent_message_chunk","content":[{"type":"text","text":"first"},{"type":"text","text":" second"}]}}""",
        ).jsonObject).single()
        assertEquals(AcpEvent.TextChunk("s2", "first second"), update)
        assertEquals("Reply", codec.parsePromptResultText(json.parseToJsonElement("""{"content":[{"type":"text","text":"Reply"}],"stopReason":"end_turn"}""")))
        assertEquals("end_turn", codec.parsePromptStopReason(json.parseToJsonElement("""{"stopReason":"end_turn"}""")))

        val mode = codec.parseSessionUpdate(json.parseToJsonElement("""{"sessionId":"s2","update":{"sessionUpdate":"current_mode_update","currentModeId":"ask"}}""").jsonObject).single()
        assertEquals(AcpEvent.CurrentModeUpdated("s2", "ask"), mode)
        val config = codec.parseSessionUpdate(json.parseToJsonElement("""{"sessionId":"s2","update":{"sessionUpdate":"config_option_update","configOptions":[{"id":"temperature","name":"Temperature","currentValue":0.2},{"id":"api_key","currentValue":"hidden"}]}}""").jsonObject).single() as AcpEvent.ConfigOptionsUpdated
        assertEquals(2, config.options.size)
        assertEquals("[redacted]", config.options.last().currentValue!!.jsonPrimitive.content)
    }

    @Test fun traceSummaryIsBoundedAndNeverIncludesPromptOrSecretValues() {
        val frame = """{"jsonrpc":"2.0","id":3,"method":"session/prompt","params":{"prompt":[{"type":"text","text":"private prompt"}],"api_key":"secret-value"}}"""
        val summary = codec.redactedFrameSummary(frame, 220)
        assertTrue(summary.length <= 220)
        assertTrue(summary.contains("session/prompt"))
        assertTrue(!summary.contains("private prompt"))
        assertTrue(!summary.contains("secret-value"))
    }

    private fun event(update: String, fields: String): AcpEvent = codec.parseNotificationEvents(
        codec.decodeLine("""{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"s","update":{"sessionUpdate":"$update",$fields}}}""") as AcpInboundFrame.Notification,
        "s",
    ).single()
}
