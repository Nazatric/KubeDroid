package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.sandbox.ContainerCommand
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.5-b1 endpoint verification (device `POST /session HTTP 405`): with
 * the Web-UI SPA answering `200 text/html` on the unprefixed route, the
 * boot probe must detect `/api`, and EVERY v2.5.1 endpoint the adapter
 * uses must be requested under that JSON prefix:
 *  - POST   /api/session              (newSession)
 *  - POST   /api/session/{id}/agent   (mode select)
 *  - POST   /api/session/{id}/model   (model select)
 *  - POST   /api/session/{id}/prompt  (send)
 *  - GET    /api/event                (SSE stream)
 *  - POST   /api/session/{id}/interrupt
 *  - GET    /api/provider, /api/config/providers, /api/model (listModels)
 */
class OpenCodePrefixRoutingTest {

    private val fakePaths = SandboxPaths(
        root = File("/tmp/kubedroid-prefix-test/root"),
        rootfs = File("/tmp/kubedroid-prefix-test/rootfs"),
        downloads = File("/tmp/kubedroid-prefix-test/downloads"),
        shrootLibrary = File("/tmp/kubedroid-prefix-test/shroot"),
        runtimeLib = File("/tmp/kubedroid-prefix-test/runtime"),
        tmp = File("/tmp/kubedroid-prefix-test/tmp"),
        nativeLibDir = File("/tmp/kubedroid-prefix-test/native"),
    )

    private val vault = InMemorySecretVault().apply {
        runBlocking { set(VaultKeys.OPENCODE_SERVER_PASSWORD, "test-password") }
    }

    /**
     * Simulates the device: the unprefixed health probe is the SPA's
     * `200 text/html` catch-all; the `/api` prefix is the real JSON API.
     */
    private class RecordingTransport : HttpTransport {
        val urls = mutableListOf<String>()

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult {
            urls += url
            return when {
                // P1.6 device shape: the unprefixed route is the SPA
                // catch-all (200 text/html); `/api/info` is the real
                // JSON server-info route from openapi.json@v2.5.1.
                url.endsWith("/info") && !url.contains("/api/") ->
                    HttpResult(200, "<!DOCTYPE html><html>spa</html>", "text/html")
                url.endsWith("/api/info") ->
                    HttpResult(200, """{"version":"2.5.1"}""", "application/json")
                url.endsWith("/provider") ->
                    HttpResult(
                        200,
                        """{"providers":{"google":{"models":{"gemini-2.5-flash":{"name":"Gemini 2.5 Flash"}}}}}""",
                        "application/json",
                    )
                else -> HttpResult(200, "{}", "application/json")
            }
        }

        override suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult {
            urls += url
            val payload = if (url.endsWith("/session") && !url.contains("/session/")) {
                """{"id":"s1"}"""
            } else {
                "{}"
            }
            return HttpResult(200, payload, "application/json")
        }

        override fun sseLines(url: String, headers: Map<String, String>): Flow<String> {
            urls += url
            return flowOf() // stream closes immediately — URLs are the assertion
        }
    }

    private val adaptersToShutdown = mutableListOf<OpenCodeAdapter>()

    @After
    fun tearDown() {
        adaptersToShutdown.forEach { adapter -> runBlocking { adapter.shutdown() } }
        adaptersToShutdown.clear()
    }

    @Test
    fun `SPA HTML probe yields the api prefix and every endpoint rides it`() = runBlocking {
        val transport = RecordingTransport()
        val adapter = OpenCodeAdapter(
            paths = fakePaths,
            engine = EngineChoice.SHROOT,
            vault = vault,
            transport = transport,
            spawn = { _: ContainerCommand -> ProcessBuilder("sleep", "300").start() },
            killStaleServes = {},
        )
        adaptersToShutdown += adapter

        assertTrue("boot must succeed against the SPA/JSON pair", adapter.boot().isSuccess)

        val sid = adapter.newSession("/workspace/project")
        adapter.send(sid, "hello", null, null, AgentMode.BUILD).collect { }
        adapter.abort(sid)
        adapter.listModels()

        // Business traffic (everything except the probe GETs) must be
        // prefixed with /api — a bare "" prefix would have sent POST
        // /session into the SPA router (HTTP 405 on device).
        val business = transport.urls.filter {
            !(it.endsWith("/info") && !it.contains("/api/"))
        }
        assertTrue("expected prefixed business calls, got: $transport.urls", business.isNotEmpty())
        for (url in business) {
            assertTrue("escaped the JSON prefix: $url", url.contains("/api/"))
        }
        // The exact endpoints named in the fix contract.
        assertTrue(transport.urls.any { it.endsWith("/api/session") })
        assertTrue(transport.urls.any { it.endsWith("/api/session/s1/prompt") })
        assertTrue(transport.urls.any { it.endsWith("/api/session/s1/interrupt") })
        assertTrue(transport.urls.any { it.endsWith("/api/event") })
        assertTrue(transport.urls.any { it.endsWith("/api/provider") })
        // The probe itself saw BOTH answers (SPA html + real JSON).
        assertTrue(transport.urls.any { it.endsWith("/info") && !it.contains("/api/") })
        assertTrue(transport.urls.any { it.endsWith("/api/info") })
    }
}
