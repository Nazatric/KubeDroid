package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.sandbox.ContainerCommand
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.1 (device video_1 02:34): `IllegalStateException: opencode serve
 * exited during boot … Error: Failed to start server. Is port 4096 in
 * use?` — the adapter hardcoded 4096, a stale serve (guest-session
 * children outlive the app) held it, the spawn died, and `probePrefix`
 * happily talked to the STALE server (`POST /session HTTP 405`).
 *
 * Contract: stale serves are killed first, the port is chosen by bind
 * probe (4096 preferred, OS-assigned fallback), and EVERY request goes
 * to `127.0.0.1:<chosen>` — never to a server we did not spawn.
 */
class OpenCodeAdapterPortTest {

    private val fakePaths = SandboxPaths(
        root = File("/tmp/kubedroid-port-test/root"),
        rootfs = File("/tmp/kubedroid-port-test/rootfs"),
        downloads = File("/tmp/kubedroid-port-test/downloads"),
        shrootLibrary = File("/tmp/kubedroid-port-test/shroot"),
        runtimeLib = File("/tmp/kubedroid-port-test/runtime"),
        tmp = File("/tmp/kubedroid-port-test/tmp"),
        nativeLibDir = File("/tmp/kubedroid-port-test/native"),
    )

    private val vault = InMemorySecretVault().apply {
        runBlocking { set(VaultKeys.OPENCODE_SERVER_PASSWORD, "test-password") }
    }

    /** Records every URL the adapter talks to. */
    private class RecordingTransport : HttpTransport {
        val gets = mutableListOf<String>()
        override suspend fun get(url: String, headers: Map<String, String>): HttpResult {
            gets += url
            // P1.6: the probe rides real openapi routes (`/api/info`).
            return if (url.endsWith("/api/info")) {
                HttpResult(200, """{"version":"2.5.1"}""", "application/json")
            } else {
                HttpResult(404, "{}")
            }
        }

        override suspend fun post(url: String, headers: Map<String, String>, body: String) =
            HttpResult(200, """{"id":"s"}""")

        override fun sseLines(url: String, headers: Map<String, String>) = flowOf<String>()
    }

    private val adaptersToShutdown = mutableListOf<OpenCodeAdapter>()

    @After
    fun tearDown() {
        adaptersToShutdown.forEach { adapter -> runBlocking { adapter.shutdown() } }
        adaptersToShutdown.clear()
    }

    /** The `--port <n>` value the spawn command carries. */
    private fun spawnedPort(command: ContainerCommand): String {
        val argv = command.guestCommand ?: command.args
        val index = argv.indexOf("--port")
        assertTrue("--port missing from spawn argv: $argv", index >= 0 && index + 1 < argv.size)
        return argv[index + 1]
    }

    private fun holdPort(port: Int): ServerSocket = ServerSocket().apply {
        reuseAddress = true
        bind(InetSocketAddress("127.0.0.1", port))
    }

    @Test
    fun `held 4096 forces an OS-assigned port and every request follows it`() = runBlocking {
        val held = holdPort(OpenCodeProtocol.DEFAULT_PORT)
        val events = mutableListOf<String>()
        val transport = RecordingTransport()
        val adapter = OpenCodeAdapter(
            paths = fakePaths,
            engine = EngineChoice.SHROOT,
            vault = vault,
            transport = transport,
            spawn = { command ->
                events += "spawn:${spawnedPort(command)}"
                ProcessBuilder("sleep", "300").start()
            },
            killStaleServes = { events += "kill-stale" },
        )
        adaptersToShutdown += adapter
        try {
            val result = adapter.boot()
            assertTrue("boot must succeed while 4096 is held: ${result.exceptionOrNull()}", result.isSuccess)

            assertEquals(
                "stale kill must happen before the spawn",
                listOf("kill-stale", "spawn"),
                events.map { it.substringBefore(':') },
            )
            val chosen = events.first { it.startsWith("spawn:") }.substringAfter(':')
            assertTrue("fallback port must be a real ephemeral port: $chosen", chosen.toIntOrNull() != null)
            assertFalse(
                "must NOT spawn on the held port 4096: $chosen",
                chosen == OpenCodeProtocol.DEFAULT_PORT.toString(),
            )
            assertTrue("health probes must target the chosen port", transport.gets.isNotEmpty())
            for (url in transport.gets) {
                assertTrue(
                    "request escaped the chosen port: $url",
                    url.startsWith("http://127.0.0.1:$chosen"),
                )
            }
        } finally {
            held.close()
        }
    }

    @Test
    fun `free 4096 is still preferred`() = runBlocking {
        val transport = RecordingTransport()
        val adapter = OpenCodeAdapter(
            paths = fakePaths,
            engine = EngineChoice.SHROOT,
            vault = vault,
            transport = transport,
            spawn = { command ->
                assertEquals(
                    OpenCodeProtocol.DEFAULT_PORT.toString(),
                    spawnedPort(command),
                )
                ProcessBuilder("sleep", "300").start()
            },
            killStaleServes = {},
        )
        adaptersToShutdown += adapter
        assertTrue(adapter.boot().isSuccess)
        assertTrue(
            transport.gets.all { it.startsWith("http://127.0.0.1:${OpenCodeProtocol.DEFAULT_PORT}") },
        )
    }

    @Test
    fun `pickServePort never throws Already bound and returns a bindable port`() {
        val adapter = OpenCodeAdapter(
            paths = fakePaths,
            engine = EngineChoice.SHROOT,
            vault = vault,
            transport = RecordingTransport(),
            spawn = { ProcessBuilder("sleep", "300").start() },
            killStaleServes = {},
        )
        val free = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("127.0.0.1", 0))
        }
        try {
            val port = adapter.pickServePort()
            assertTrue(port in 1..65535)
            assertNotEqualsPort(free.localPort, port)
        } finally {
            free.close()
        }
    }

    private fun assertNotEqualsPort(unexpected: Int, actual: Int) {
        org.junit.Assert.assertNotEquals(
            "picked the already-bound test port",
            unexpected,
            actual,
        )
    }
}
