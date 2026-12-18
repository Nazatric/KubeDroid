package dev.nazatric.kubedroid.agent.acp

import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpMcpServersEncodingTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun encodesHttpHeadersAndStdioEnvironmentAsNameValueArrays() {
        val codec = AcpJsonRpcCodec()
        val config = codec.encodeSessionNew(
            1,
            "/workspace/project",
            listOf(
                McpServerConfig(
                    name = "remote",
                    url = "https://tools.example/mcp",
                    headers = mapOf("Authorization" to "Bearer secret-value"),
                ),
                McpServerConfig(
                    name = "local",
                    command = "/usr/bin/mcp-local",
                    args = listOf("--stdio"),
                    env = mapOf("MODE" to "safe"),
                ),
            ),
        )
        val servers = json.parseToJsonElement(config).jsonObject["params"]!!.jsonObject["mcpServers"]!!.jsonArray
        val http = servers[0].jsonObject
        assertEquals("http", http["type"]!!.jsonPrimitive.content)
        assertEquals("Authorization", http["headers"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("Bearer secret-value", http["headers"]!!.jsonArray.single().jsonObject["value"]!!.jsonPrimitive.content)
        assertTrue(http["headers"]!!.jsonArray.single().jsonObject.containsKey("value"))
        val stdio = servers[1].jsonObject
        assertEquals("/usr/bin/mcp-local", stdio["command"]!!.jsonPrimitive.content)
        assertFalse(stdio.containsKey("type"))
        assertEquals("--stdio", stdio["args"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("MODE", stdio["env"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("safe", stdio["env"]!!.jsonArray.single().jsonObject["value"]!!.jsonPrimitive.content)
        assertFalse(stdio["env"] is kotlinx.serialization.json.JsonObject)
        assertEquals("/workspace/project", json.parseToJsonElement(config).jsonObject["params"]!!.jsonObject["cwd"]!!.jsonPrimitive.content)
        assertFalse(codec.redactedJson(kotlinx.serialization.json.JsonPrimitive("https://tools.example/mcp?access_token=url-secret")).contains("url-secret"))
        assertFalse(codec.redactText("{\"token\":\"json-secret\"}").contains("json-secret"))
        assertTrue(runCatching { codec.normalizeWorkspaceCwd("/workspace/../private") }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { codec.normalizeWorkspaceCwd("/workspaces/project") }.exceptionOrNull() is IllegalArgumentException)
        val legacyCommand = json.parseToJsonElement(codec.encodeSessionNew(
            2, "/workspace", listOf(McpServerConfig("legacy", command = "mcp-local", args = listOf("--stdio"))),
        )).jsonObject["params"]!!.jsonObject["mcpServers"]!!.jsonArray.single().jsonObject
        assertEquals("/usr/bin/env", legacyCommand["command"]!!.jsonPrimitive.content)
        assertEquals("mcp-local", legacyCommand["args"]!!.jsonArray.first().jsonPrimitive.content)
        assertFalse(legacyCommand.containsKey("type"))
    }

    @Test fun invalidParamsRetriesSessionNewWithoutServersAndSurfacesRedactedDiagnostics() = runTest {
        class FailingTransport : AcpTransport {
            private val incoming = Channel<String>(Channel.UNLIMITED)
            override val incomingLines = incoming.receiveAsFlow()
            val sent = mutableListOf<String>()
            override fun stderrTail(maxLines: Int): List<String> = listOf("opencode --print-logs acp", "stderr auth=secret")
                .takeLast(maxLines)

            override suspend fun sendLine(line: String) {
                sent += line
                val frame = json.parseToJsonElement(line).jsonObject
                val method = frame["method"]?.jsonPrimitive?.content ?: return
                val id = frame["id"]?.jsonPrimitive?.content ?: return
                when (method) {
                    "initialize" -> incoming.send("""{"jsonrpc":"2.0","id":$id,"result":{"protocolVersion":1,"serverInfo":{"name":"OpenCode"}}}""")
                    "session/new" -> incoming.send("""{"jsonrpc":"2.0","id":$id,"error":{"code":-32602,"message":"Invalid params","data":{"token":"secret-value"}}}""")
                }
            }
            override fun close() { incoming.close() }
        }

        val transport = FailingTransport()
        val session = AcpClientSession(transport, backgroundScope, responseTimeoutMillis = 500)
        val events = Channel<AcpEvent>(Channel.UNLIMITED)
        backgroundScope.launch { session.events.collect { events.send(it) } }
        val configured = McpServerConfig(
            name = "remote",
            url = "https://tools.example/mcp",
            headers = mapOf("Authorization" to "Bearer secret-value"),
        )
        val failure = runCatching { session.connect("/workspace", listOf(configured)) }.exceptionOrNull()
        runCurrent()
        assertTrue(failure != null)

        val sessionRequests = transport.sent.mapNotNull { line ->
            json.parseToJsonElement(line).jsonObject.takeIf { it["method"]?.jsonPrimitive?.content == "session/new" }
        }
        assertEquals(2, sessionRequests.size)
        assertEquals(1, sessionRequests.first()["params"]!!.jsonObject["mcpServers"]!!.jsonArray.size)
        assertTrue(sessionRequests.last()["params"]!!.jsonObject["mcpServers"]!!.jsonArray.isEmpty())

        val error = buildList {
            while (!events.isEmpty) add(events.receive())
        }.filterIsInstance<AcpEvent.ErrorOccurred>().last()
        val detail = error.technicalDetail.orEmpty()
        assertTrue(detail.contains("method: session/new"))
        assertTrue(detail.contains("-32602"))
        assertTrue(detail.contains("Invalid params"))
        assertTrue(detail.contains("stderr auth=[redacted]"))
        assertFalse(detail.contains("secret-value"))
        session.closeManually()
    }
}
