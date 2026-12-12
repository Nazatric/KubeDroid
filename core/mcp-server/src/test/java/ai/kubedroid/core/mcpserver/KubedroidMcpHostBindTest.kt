package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.sandbox.McpEndpoint
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.5-b4 MANDATE: calling [KubedroidMcpHost.start] from 4 parallel
 * coroutines while port 8787 is held must produce
 *  - ZERO uncaught exceptions (the old async CIO rethrow crashed on
 *    `DefaultDispatcher-worker-4` even when the sync start() call was
 *    caught — video_1.mp4 00:07),
 *  - a SINGLE live server bound to a free loopback port (port 0,
 *    OS-assigned — no close-then-rebind window),
 *  - a working MCP `initialize` response against the published URL.
 */
class KubedroidMcpHostBindTest {

    @After
    fun tearDown() {
        KubedroidMcpHost.stop()
    }

    private fun registry3(): ToolRegistry {
        val schema = buildJsonObject { put("type", "object") }
        val registry = ToolRegistry()
        repeat(3) { index ->
            registry.register(
                McpToolSpec(
                    name = "tool_$index",
                    description = "bind test tool $index",
                    schema = schema,
                    handler = { ToolOutcome.Text("ok:$index") },
                ),
            )
        }
        return registry
    }

    /** Real `sh -c <curlScript>` subprocess (same shape as the integration test). */
    private fun processExec(): McpProbe.Exec = McpProbe.Exec { script, env ->
        val builder = ProcessBuilder("sh", "-c", script)
        env.forEach { (key, value) -> builder.environment()[key] = value }
        val process = builder.start()
        val out = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("probe script timed out: ${out.take(300)}")
        }
        if (process.exitValue() != 0) {
            val err = process.errorStream.bufferedReader().readText()
            error("probe script exit ${process.exitValue()}: ${out.take(300)} ${err.take(300)}")
        }
        out
    }

    @Test
    fun `start prefers 8787 when it is free`() = runBlocking {
        val start = KubedroidMcpHost.start(registry3())
        assertTrue(start.exceptionOrNull()?.toString() ?: "ok", start.isSuccess)
        val url = McpEndpoint.url ?: error("endpoint not published")
        assertTrue("expected the preferred port, got $url", url.contains(":${McpEndpoint.PORT}/"))
    }

    @Test
    fun `4 parallel starts while 8787 is held - zero uncaught, one live server, MCP initialize works`() =
        runBlocking {
            val held = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress("127.0.0.1", McpEndpoint.PORT))
            }
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            val uncaught = ConcurrentLinkedQueue<Throwable>()
            Thread.setDefaultUncaughtExceptionHandler { _, error -> uncaught.add(error) }
            try {
                val registry = registry3()
                val results = (1..4)
                    .map { async { KubedroidMcpHost.start(registry) } }
                    .awaitAll()
                assertTrue(
                    "every parallel start must succeed idempotently: $results",
                    results.all { it.isSuccess },
                )

                // Give any stray async rethrow time to reach the default
                // handler — it must never arrive.
                delay(750)
                assertTrue("uncaught exceptions: $uncaught", uncaught.isEmpty())

                assertTrue("single live server expected", KubedroidMcpHost.isRunning())
                val url = McpEndpoint.url ?: error("endpoint not published")
                val token = McpEndpoint.token ?: error("token not published")
                assertFalse(
                    "8787 is held — the server must be on an OS-assigned port ($url)",
                    url.contains(":${McpEndpoint.PORT}/"),
                )

                // Working MCP initialize against the published endpoint.
                var probe = McpProbe.ProbeResult(ok = false, error = "not attempted")
                for (attempt in 0 until 20) {
                    probe = McpProbe.probeHttp(
                        exec = processExec(),
                        url = url,
                        authHeader = "Authorization: Bearer $token",
                        timeoutMs = 4_000,
                    )
                    if (probe.ok) break
                    delay(250L)
                }
                val detail = "error=${probe.error} tools=${probe.tools.size}"
                assertTrue("MCP initialize must work — $detail", probe.ok)
                assertNotNull("serverInfo from initialize", probe.serverInfo)
                assertTrue("tools must be listed — $detail", probe.tools.isNotEmpty())

                // Idempotency: a 5th start is a no-op, and one stop ends it.
                assertTrue(KubedroidMcpHost.start(registry).isSuccess)
                assertEquals(url, McpEndpoint.url)
            } finally {
                Thread.setDefaultUncaughtExceptionHandler(previousHandler)
                KubedroidMcpHost.stop()
                held.close()
            }
        }
}
