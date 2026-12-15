package ai.kubedroid.feature.settings.inspector

import ai.kubedroid.core.agentbridge.SharedBrainSync
import ai.kubedroid.core.mcpserver.ApkTools
import ai.kubedroid.core.mcpserver.KubedroidMcpHost
import ai.kubedroid.core.mcpserver.McpProbe
import ai.kubedroid.core.mcpserver.SandboxTools
import ai.kubedroid.core.mcpserver.ToolRegistry
import ai.kubedroid.core.sandbox.McpEndpoint
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device gate item 4/6 — the REAL end-to-end MCP path:
 * SharedBrainSync's exact JSON -> Inspector parse/schema -> live
 * in-process KubedroidMcpHost -> McpProbe over a real `sh`+curl
 * subprocess. Asserts exit 0, at least the production 15 tools, the
 * OpenCode `mcp.servers.kubedroid` schema (remote/url/Bearer/oauth),
 * and ZERO `curl: (3) URL rejected` (the device regression).
 */
class McpConfigEndToEndTest {

    @After
    fun tearDown() {
        KubedroidMcpHost.stop()
        McpEndpoint.clear()
    }

    /** Real `sh -c <curlScript>` subprocess — same shape as the host bind test. */
    private fun processExec(): McpProbe.Exec = McpProbe.Exec { script, env ->
        val builder = ProcessBuilder("sh", "-c", script)
        env.forEach { (key, value) -> builder.environment()[key] = value }
        val process = builder.start()
        val out = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("probe script timed out: ${out.take(300)}")
        }
        if (process.exitValue() != 0) {
            val err = process.errorStream.bufferedReader().readText()
            error("probe script exit ${process.exitValue()}: ${out.take(400)} ${err.take(400)}")
        }
        out
    }

    /** The production tool set: SandboxTools (3) + ApkTools (12) = 15. */
    private fun productionRegistry(): ToolRegistry {
        val tmp = Files.createTempDirectory("kubedroid-e2e").toFile()
        val root = File(tmp, "sandbox")
        val paths = SandboxPaths(
            root = root,
            rootfs = File(root, "rootfs"),
            downloads = File(root, "downloads"),
            shrootLibrary = File(root, "shroot-library"),
            runtimeLib = File(root, "runtime-lib"),
            tmp = File(root, "tmp"),
            nativeLibDir = tmp,
        )
        return ToolRegistry()
            .registerAll(
                SandboxTools(
                    paths = paths,
                    engineProvider = { null },
                    desktopAlive = { false },
                    runningApks = { emptyList() },
                ).registry().snapshot(),
            )
            .registerAll(ApkTools(null).registry().snapshot())
    }

    @Test
    fun `shared brain json - live host - probe - schema - 15 tools - no curl3`() =
        runBlocking {
            val registry = productionRegistry()
            assertEquals("production tool count", 15, registry.size())

            // Host binds FIRST; only then is the endpoint published.
            val start = KubedroidMcpHost.start(registry)
            assertTrue(start.exceptionOrNull()?.toString() ?: "ok", start.isSuccess)
            val url = McpEndpoint.url ?: error("endpoint must be published after bind")
            val token = McpEndpoint.token ?: error("token must be published after bind")

            // The EXACT JSON SharedBrainSync writes into opencode.json.
            val payload = SharedBrainSync.opencodeMcpPayload(url, token)
            val entries = McpConfigScan.parse(McpSource.OPENCODE, payload)
            assertEquals("kubedroid entry parses", 1, entries.size)
            val entry = entries.single()
            val transport = entry.transport as? McpTransport.Http
                ?: error("expected Http transport, got ${entry.transport}")

            // OpenCode v2.5.1 mcp.servers.kubedroid schema.
            assertEquals("remote", entry.raw["type"]?.jsonPrimitive?.contentOrNull)
            assertTrue(
                "url shape: ${transport.url}",
                transport.url.matches(Regex("""^http://127\.0\.0\.1:\d+/mcp$""")),
            )
            assertEquals("Authorization: Bearer $token", transport.authHeader)
            assertEquals(
                false,
                entry.raw["oauth"]?.jsonPrimitive?.contentOrNull?.toBoolean(),
            )

            // Probe through the parsed config — real curl subprocess.
            var probe = McpProbe.ProbeResult(ok = false, error = "not attempted")
            for (attempt in 0 until 24) {
                probe = McpProbe.probeHttp(
                    exec = processExec(),
                    url = transport.url,
                    authHeader = transport.authHeader,
                    timeoutMs = 5_000,
                )
                if (probe.ok) break
                delay(250L)
            }
            val detail = "ok=${probe.ok} error=${probe.error} tools=${probe.tools.size}"
            assertTrue("MCP probe must succeed — $detail", probe.ok)
            assertTrue(
                "at least the production 15 tools — $detail",
                probe.tools.size >= 15,
            )
            val errorText = probe.error ?: ""
            assertFalse(
                "curl (3) URL rejected must never happen — $detail",
                "curl (3)" in errorText,
            )
        }

    @Test
    fun `blank or non-http url fails fast without invoking curl`() = runBlocking {
        for (bad in listOf("", "   ", "ftp://x", "not a url")) {
            val probe = McpProbe.probeHttp(exec = processExec(), url = bad, authHeader = null)
            assertFalse("must not probe: $bad", probe.ok)
            assertTrue(
                "readable error for '$bad': ${probe.error}",
                (probe.error ?: "").contains("invalid MCP url"),
            )
        }
        // The script itself also refuses an empty URL (exit 64).
        assertTrue(McpProbe.curlScript(1).contains("exit 64"))
    }

    @Test
    fun `blank url entry parses as unsupported not http`() {
        val entries = McpConfigScan.parse(
            McpSource.OPENCODE,
            """{"kubedroid":{"type":"remote","url":"","oauth":false}}""",
        )
        val transport = entries.single().transport
        assertTrue("got $transport", transport is McpTransport.Unsupported)
        assertTrue(
            (transport as McpTransport.Unsupported).reason.contains("blank url"),
        )
    }
}
