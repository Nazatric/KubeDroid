package ai.kubedroid.feature.settings.inspector

import ai.kubedroid.core.agentbridge.SharedBrainSync
import ai.kubedroid.core.mcpserver.McpProbe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device report: `kubedroid (OpenCode)` and `kubedroid (Claude)` showed
 * `Broken — missing url/command (type=?)` because a null MCP endpoint was
 * serialized as an empty object. These tests feed the EXACT payload
 * [SharedBrainSync] writes into the Inspector's parser and probe builder
 * to prove the entry parses as a valid HTTP MCP server with URL +
 * Bearer header.
 */
class SharedBrainSyncMcpRoundTripTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun kubedroidEntry(payload: String): String =
        json.parseToJsonElement(payload).jsonObject.getValue("kubedroid").toString()

    @Test
    fun `opencode kubedroid entry parses as http server with bearer header`() {
        val payload = SharedBrainSync.opencodeMcpPayload("http://127.0.0.1:8787/mcp", "tok-abc")
        val entries = McpConfigScan.parse(McpSource.OPENCODE, kubedroidEntry(payload))
        assertEquals(1, entries.size)
        val transport = entries.single().transport
        assertTrue("expected Http, got $transport", transport is McpTransport.Http)
        transport as McpTransport.Http
        assertEquals("http://127.0.0.1:8787/mcp", transport.url)
        assertEquals("Authorization: Bearer tok-abc", transport.authHeader)
    }

    @Test
    fun `claude kubedroid entry parses as http server with bearer header`() {
        val payload = SharedBrainSync.claudeMcpPayload("http://127.0.0.1:8787/mcp", "tok-abc")
        val entries = McpConfigScan.parse(McpSource.CLAUDE, kubedroidEntry(payload))
        assertEquals(1, entries.size)
        val transport = entries.single().transport
        assertTrue("expected Http, got $transport", transport is McpTransport.Http)
        transport as McpTransport.Http
        assertEquals("http://127.0.0.1:8787/mcp", transport.url)
        assertEquals("Authorization: Bearer tok-abc", transport.authHeader)
    }

    @Test
    fun `null endpoint never produces a writable payload`() {
        // The root cause on device: a missing URL still wrote `{"kubedroid":{}}`.
        assertNull(SharedBrainSync.brainPayloads(null, "tok"))
        assertNull(SharedBrainSync.brainPayloads("http://127.0.0.1:8787/mcp", null))
        assertNotNull(SharedBrainSync.brainPayloads("http://127.0.0.1:8787/mcp", "tok"))
    }

    @Test
    fun `empty kubedroid object is exactly the old broken parse`() {
        // Documents why the deferred path exists: `{}` = type=? Unsupported.
        val entries = McpConfigScan.parse(McpSource.OPENCODE, """{"kubedroid":{}}""")
        val transport = entries.single().transport
        assertTrue(transport is McpTransport.Unsupported)
        assertEquals(
            "missing url/command (type=?)",
            (transport as McpTransport.Unsupported).reason,
        )
    }

    @Test
    fun `probe builder reaches a fake server with parsed url and auth`() = runBlocking {
        val payload = SharedBrainSync.opencodeMcpPayload("http://127.0.0.1:8787/mcp", "tok-abc")
        val transport = McpConfigScan.parse(McpSource.OPENCODE, kubedroidEntry(payload))
            .single().transport as McpTransport.Http
        var seenAuth: String? = null
        val exec = McpProbe.Exec { _, env ->
            seenAuth = env["KUBE_PROBE_AUTH"]
            val body = env.getValue("KUBE_RPC_BODY")
            if (body.contains("\"initialize\"")) {
                """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18",
                    "serverInfo":{"name":"kubedroid-host","version":"1.0.0"},
                    "capabilities":{}}}""".trimIndent()
            } else {
                """{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"sandbox_status"}]}}"""
            }
        }
        val result = McpProbe.probeHttp(exec, transport.url, transport.authHeader)
        assertTrue(result.error ?: "probe failed", result.ok)
        assertEquals(listOf("sandbox_status"), result.tools)
        assertEquals("kubedroid-host 1.0.0", result.serverInfo)
        assertEquals("Authorization: Bearer tok-abc", seenAuth)
    }
}
