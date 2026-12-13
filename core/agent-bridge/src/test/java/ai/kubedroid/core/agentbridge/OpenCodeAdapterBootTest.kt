package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-4 (device video_1): `IllegalStateException: opencode adapter not
 * booted (no cached path prefix)` — `listModels()`/`newSession()`
 * required a prior boot() and threw the raw exception into the banner.
 * Contract 3b: they must AUTO-BOOT (mutex-guarded) instead; when boot
 * genuinely fails, the error must be the REAL serve failure, never the
 * derived "no cached path prefix".
 */
class OpenCodeAdapterBootTest {

    private val fakePaths = SandboxPaths(
        root = File("/tmp/kubedroid-test/root"),
        rootfs = File("/tmp/kubedroid-test/rootfs"),
        downloads = File("/tmp/kubedroid-test/downloads"),
        shrootLibrary = File("/tmp/kubedroid-test/shroot"),
        runtimeLib = File("/tmp/kubedroid-test/runtime"),
        tmp = File("/tmp/kubedroid-test/tmp"),
        nativeLibDir = File("/tmp/kubedroid-test/native"),
    )

    private val vault = InMemorySecretVault().apply {
        runBlocking { set(VaultKeys.OPENCODE_SERVER_PASSWORD, "test-password") }
    }

    /** Canned opencode endpoints: health OK, one live model. */
    private class FakeTransport : HttpTransport {
        override suspend fun get(url: String, headers: Map<String, String>): HttpResult = when {
            // P1.6: the probe rides real openapi routes — `/api/info`
            // answers JSON, the unprefixed SPA/404 answers never count.
            url.endsWith("/api/info") ->
                HttpResult(200, """{"version":"2.5.1"}""", "application/json")
            url.endsWith("/model") ->
                HttpResult(
                    200,
                    """{"providers":{"fake":{"models":{
                        "fake/live":{"name":"Live Model","reasoning":false}
                    }}}}""",
                )
            else -> HttpResult(404, "{}")
        }

        override suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult =
            HttpResult(200, """{"id":"session-1"}""")

        override fun sseLines(url: String, headers: Map<String, String>) = flowOf<String>()
    }

    private fun adapter(
        spawn: (ai.kubedroid.core.sandbox.ContainerCommand) -> Process,
    ) = OpenCodeAdapter(
        paths = fakePaths,
        engine = EngineChoice.SHROOT,
        vault = vault,
        transport = FakeTransport(),
        spawn = spawn,
    )

    private val aliveSpawn: (ai.kubedroid.core.sandbox.ContainerCommand) -> Process = {
        ProcessBuilder("sleep", "300").start()
    }

    private val adaptersToShutdown = mutableListOf<OpenCodeAdapter>()

    @After
    fun tearDown() {
        adaptersToShutdown.forEach { adapter ->
            kotlinx.coroutines.runBlocking { adapter.shutdown() }
        }
        adaptersToShutdown.clear()
    }

    @Test
    fun `listModels auto-boots a fresh adapter instead of throwing no cached path prefix`() = runBlocking {
        val adapter = adapter(aliveSpawn)
        adaptersToShutdown += adapter
        // NOTE: boot() is NEVER called explicitly — prefix starts null.
        val models = try {
            adapter.listModels()
        } catch (error: Throwable) {
            assertFalse(
                "must not throw the derived prefix error: ${error.message}",
                (error.message ?: "").contains("no cached path prefix"),
            )
            throw error
        }
        assertTrue("auto-boot must yield the live model list", models.isNotEmpty())
        assertEquals("Live Model", models.first().displayName)
        assertEquals(EngineId.OPENCODE, models.first().engine)
    }

    @Test
    fun `newSession auto-boots a fresh adapter`() = runBlocking {
        val adapter = adapter(aliveSpawn)
        adaptersToShutdown += adapter
        val session = adapter.newSession("/workspace/project")
        assertEquals("session-1", session)
    }

    @Test
    fun `a real boot failure surfaces the serve failure not the prefix message`() = runBlocking {
        val adapter = adapter(spawn = { throw java.io.IOException("spawn denied (test)") })
        adaptersToShutdown += adapter
        val error = runCatching { adapter.listModels() }.exceptionOrNull()
        assertTrue("listModels must fail when boot fails", error != null)
        val message = error?.message ?: ""
        assertTrue("must describe the boot failure: $message", message.contains("boot failed"))
        assertFalse(
            "must not be the old derived prefix error: $message",
            message.contains("no cached path prefix"),
        )
        assertTrue("must carry the spawn cause: $message", message.contains("spawn denied"))
    }

    @Test
    fun `boot is idempotent under repeated calls`() = runBlocking {
        val adapter = adapter(aliveSpawn)
        adaptersToShutdown += adapter
        assertTrue(adapter.boot().isSuccess)
        val prefixProbe = adapter.listModels()
        assertTrue(adapter.boot().isSuccess)
        assertEquals(prefixProbe.size, adapter.listModels().size)
        Unit
    }
}
