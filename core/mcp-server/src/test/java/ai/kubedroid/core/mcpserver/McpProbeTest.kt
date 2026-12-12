package ai.kubedroid.core.mcpserver

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProbeTest {

    // ------------------------------------------------------------- rpcBody

    @Test
    fun `rpc body is exact json rpc 2`() {
        assertEquals(
            """{"jsonrpc":"2.0","id":1,"method":"initialize"}""",
            McpProbe.rpcBody(1, "initialize"),
        )
        assertTrue(McpProbe.rpcBody(2, "tools/list").contains("\"method\":\"tools/list\""))
    }

    // -------------------------------------------------------- parseHttpBody

    @Test
    fun `plain json body parses`() {
        val body = """{"jsonrpc":"2.0","id":1,"result":{"ok":true}}"""
        val parsed = McpProbe.parseHttpBody(body)
        assertNotNull(parsed)
        assertTrue(parsed!!["result"] != null)
    }

    @Test
    fun `sse body extracts the data line`() {
        val sse = """
            event: message
            data: {"jsonrpc":"2.0","id":1,"result":{"serverInfo":{"name":"srv"}}}

        """.trimIndent()
        val parsed = McpProbe.parseHttpBody(sse)
        assertNotNull(parsed)
        assertEquals("srv", (parsed!!["result"] as kotlinx.serialization.json.JsonObject)
            .let { it["serverInfo"] }.let { (it as kotlinx.serialization.json.JsonObject)["name"] }
            .let { (it as kotlinx.serialization.json.JsonPrimitive).content })
    }

    @Test
    fun `garbage and empty bodies return null`() {
        assertNull(McpProbe.parseHttpBody(""))
        assertNull(McpProbe.parseHttpBody("connection refused"))
        assertNull(McpProbe.parseHttpBody("data: [DONE]"))
    }

    // ----------------------------------------------------------- probeHttp

    @Test
    fun `http probe reports tools and latency from a fake exec`() = runBlocking {
        val exec = McpProbe.Exec { _, env ->
            val body = env.getValue("KUBE_RPC_BODY")
            if (body.contains("\"initialize\"")) {
                """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18",
                    "serverInfo":{"name":"fake","version":"9.9"},"capabilities":{}}}"""
            } else {
                """{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"alpha"},{"name":"beta"}]}}"""
            }
        }
        val result = McpProbe.probeHttp(exec, "http://127.0.0.1:9/mcp")
        assertTrue(result.ok)
        assertEquals(listOf("alpha", "beta"), result.tools)
        assertEquals("fake 9.9", result.serverInfo)
        assertNull(result.error)
    }

    @Test
    fun `http probe surfaces initialize rejection with exact error`() = runBlocking {
        val exec = McpProbe.Exec { _, _ ->
            """{"jsonrpc":"2.0","id":1,"error":{"code":-32600,"message":"Invalid Request"}}"""
        }
        val result = McpProbe.probeHttp(exec, "http://127.0.0.1:9/mcp")
        assertFalse(result.ok)
        assertTrue(result.error!!.contains("Invalid Request"))
    }

    @Test
    fun `curl timeout is a baked ascii integer immediately after -m`() {
        // Device: `curl: option -m: expected a proper numerical parameter`
        // (exit 2) — the env var arrived empty. Assert exact argv tokens.
        for (seconds in listOf(1, 8, 60, 600)) {
            val script = McpProbe.curlScript(seconds)
            val matches = Regex("-m (\\S+)").findAll(script).map { it.groupValues[1] }.toList()
            assertEquals("single curl invocation in script", 1, matches.size)
            for (token in matches) {
                assertEquals("token for ${seconds}s", seconds.toString(), token)
                assertTrue(token.all { it in '0'..'9' })
            }
            assertTrue(!script.contains("KUBE_CURL_TIMEOUT"))
        }
        // P0-5: session handshake plumbing lives in the script itself.
        val scripted = McpProbe.curlScript(8)
        assertTrue(scripted.contains("-i"))
        assertTrue(scripted.contains("Mcp-Session-Id: \$KUBE_PROBE_SESSION"))
        assertTrue(scripted.contains("MCP-Protocol-Version: ${McpProbe.PROTOCOL_VERSION}"))
        assertTrue(scripted.contains("Accept: application/json, text/event-stream"))
        // Budget conversion clamps to a sane ASCII range.
        assertEquals(8, McpProbe.timeoutSecondsFor(8_000L))
        assertEquals(1, McpProbe.timeoutSecondsFor(0L))
        assertEquals(1, McpProbe.timeoutSecondsFor(-5L))
        assertEquals(600, McpProbe.timeoutSecondsFor(999_999L))
        assertEquals(McpProbe.DEFAULT_TIMEOUT_SECONDS, McpProbe.timeoutSecondsFor(McpProbe.DEFAULT_TIMEOUT_MS))
    }

    @Test
    fun `http probe passes url and auth via env only`() = runBlocking {
        var seenUrl: String? = null
        var seenAuth: String? = null
        val exec = McpProbe.Exec { script, env ->
            seenUrl = env["KUBE_PROBE_URL"]
            seenAuth = env["KUBE_PROBE_AUTH"]
            // The script itself must never contain the secrets.
            assertFalse(script.contains("Bearer"))
            assertFalse(script.contains("http://"))
            """{"jsonrpc":"2.0","id":1,"result":{"serverInfo":{"name":"x"}}}"""
        }
        McpProbe.probeHttp(exec, "http://127.0.0.1:9/mcp", authHeader = "Authorization: Bearer s3cret")
        assertEquals("http://127.0.0.1:9/mcp", seenUrl)
        assertEquals("Authorization: Bearer s3cret", seenAuth)
    }

    // ---------------------------------------------------------- probeStdio

    @Test
    fun `stdio probe reads initialize and tools from a local fake server`() {
        val fakeServer = File.createTempFile("fake-mcp", ".sh").apply {
            writeText(
                """
                read -r _line1
                read -r _line2
                echo '{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18","serverInfo":{"name":"fake-stdio","version":"0.1"},"capabilities":{}}}'
                echo '{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"one"}]}}'
                """.trimIndent(),
            )
            setExecutable(true)
        }
        try {
            val result = runBlocking {
                McpProbe.probeStdio(
                    start = { command -> ProcessBuilder(command).start() },
                    command = "sh ${fakeServer.absolutePath}",
                    timeoutMs = 5_000,
                )
            }
            assertTrue("expected ok, got ${result.error}", result.ok)
            assertEquals(listOf("one"), result.tools)
        } finally {
            fakeServer.delete()
        }
    }

    @Test
    fun `stdio probe fails cleanly when the server never answers`() {
        val silent = File.createTempFile("silent-mcp", ".sh").apply {
            writeText("sleep 30")
            setExecutable(true)
        }
        try {
            val result = runBlocking {
                McpProbe.probeStdio(
                    start = { command -> ProcessBuilder(command).start() },
                    command = "sh ${silent.absolutePath}",
                    timeoutMs = 600,
                )
            }
            assertFalse(result.ok)
            assertNotNull(result.error)
        } finally {
            silent.delete()
        }
    }
}
