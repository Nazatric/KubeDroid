package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.sandbox.McpEndpoint
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-5 MANDATE: a REAL in-process Ktor `KubedroidMcpHost` probed by the
 * REAL `McpProbe` over `curl` — the exact on-device path that used to
 * fail with `tools/list rejected: {"code":-32000,"message":"Bad Request:
 * Server not initialized"}` because Ktor's `mcpStreamableHttp` is
 * session-stateful and the probe never captured `Mcp-Session-Id`.
 *
 * Asserts: status Working (ok), `tools.size >= 14`, zero -32000.
 */
class McpSessionIntegrationTest {

    @After
    fun tearDown() {
        KubedroidMcpHost.stop()
    }

    /** Production-shaped registry: the app registers ≥14 tools. */
    private fun registry14(): ToolRegistry {
        val schema = buildJsonObject { put("type", "object") }
        val registry = ToolRegistry()
        repeat(14) { index ->
            registry.register(
                McpToolSpec(
                    name = "tool_$index",
                    description = "integration tool $index",
                    schema = schema,
                    handler = { ToolOutcome.Text("ok:$index") },
                ),
            )
        }
        return registry
    }

    /**
     * Real `sh -c <curlScript>` subprocess with the probe's env — the
     * same shape as `McpProbe.containerExec` minus the container.
     */
    private fun processExec(): McpProbe.Exec = McpProbe.Exec { script, env ->
        val builder = ProcessBuilder("sh", "-c", script)
        env.forEach { (key, value) -> builder.environment()[key] = value }
        val process = builder.start()
        val out = process.inputStream.bufferedReader().readText()
        val finished = process.waitFor(15, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            error("probe curl timed out")
        }
        if (process.exitValue() != 0) {
            val err = process.errorStream.bufferedReader().readText()
            error("probe curl exit ${process.exitValue()}: ${out.take(300)} ${err.take(300)}")
        }
        out
    }

    @Test
    fun `ktor host plus real curl probe reports working with at least 14 tools`() = runBlocking {
        val start = KubedroidMcpHost.start(registry14())
        assertTrue("host must start: ${start.exceptionOrNull()}", start.isSuccess)
        val url = McpEndpoint.url ?: error("endpoint not published")
        val token = McpEndpoint.token ?: error("token not published")

        // CIO may finish binding asynchronously after start(wait=false) —
        // retry briefly instead of racing it.
        var result = McpProbe.ProbeResult(ok = false, error = "not attempted")
        for (attempt in 0 until 20) {
            result = McpProbe.probeHttp(
                exec = processExec(),
                url = url,
                authHeader = "Authorization: Bearer $token",
                timeoutMs = 4_000,
            )
            if (result.ok) break
            kotlinx.coroutines.delay(250L)
        }

        val detail = "error=${result.error} tools=${result.tools.size}"
        assertTrue("probe must be Working — $detail", result.ok)
        assertTrue(
            "zero -32000 (Server not initialized) — $detail",
            result.error == null || !result.error!!.contains("-32000"),
        )
        assertTrue("tools.size must be >= 14 — $detail", result.tools.size >= 14)
        assertNotNull("serverInfo must come back through the session", result.serverInfo)
        assertEquals(null, result.error)
    }

    @Test
    fun `probe fails cleanly with a wrong bearer token`() = runBlocking {
        val start = KubedroidMcpHost.start(registry14())
        assertTrue(start.isSuccess)
        val url = McpEndpoint.url ?: error("endpoint not published")
        val result = McpProbe.probeHttp(
            exec = processExec(),
            url = url,
            authHeader = "Authorization: Bearer wrong-token",
            timeoutMs = 4_000,
        )
        assertTrue("401 must surface as a failure, not a hang", !result.ok)
        assertNotNull(result.error)
    }
}
