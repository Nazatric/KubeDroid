package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.HttpResult
import ai.kubedroid.core.agentbridge.HttpTransport
import ai.kubedroid.core.agentbridge.OpenCodeAdapter
import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.sandbox.ContainerCommand
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.6-b1 MANDATED PROOF (device `81ed0d0`, "hi" -> empty reply): drive
 * the REAL OpenCodeAdapter with the EXACT opencode v2.5.1 wire —
 * strict `{"text": ...}` prompt body (openapi.json@v2.5.1) and
 * `{id, created, type, location, data}` V2Event frames on GET
 * /api/event — and prove that ChatController renders VISIBLE streaming
 * assistant text, and that `session.execution.failed` surfaces as a
 * visible ErrorCard which the trailing `session.idle` can never mask
 * as a silent success.
 */
class OpenCodeV2WireTest {

    private val fakePaths = SandboxPaths(
        root = File("/tmp/kubedroid-v2wire-test/root"),
        rootfs = File("/tmp/kubedroid-v2wire-test/rootfs"),
        downloads = File("/tmp/kubedroid-v2wire-test/downloads"),
        shrootLibrary = File("/tmp/kubedroid-v2wire-test/shroot"),
        runtimeLib = File("/tmp/kubedroid-v2wire-test/runtime"),
        tmp = File("/tmp/kubedroid-v2wire-test/tmp"),
        nativeLibDir = File("/tmp/kubedroid-v2wire-test/native"),
    )

    private val vault = InMemorySecretVault().apply {
        runBlocking { set(VaultKeys.OPENCODE_SERVER_PASSWORD, "test-password") }
    }

    /** One V2Event as the server writes it: `event:` + `data:` + blank. */
    private fun v2Frame(type: String, dataJson: String): List<String> = listOf(
        "event: $type",
        """data: {"id":"e","created":1,"type":"$type","location":"session","data":$dataJson}""",
        "",
    )

    /**
     * Device-faithful transport: SPA html on the unprefixed probe, JSON
     * under /api, strict prompt acknowledgement, and a scripted SSE bus.
     */
    private class V2Transport(private val frames: List<List<String>>) : HttpTransport {
        val urls = mutableListOf<String>()
        val promptBodies = mutableListOf<String>()

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult {
            urls += url
            return when {
                url.endsWith("/global/health") && !url.contains("/api/") ->
                    HttpResult(200, "<!DOCTYPE html><html>spa</html>", "text/html")
                url.endsWith("/global/health") ->
                    HttpResult(200, """{"version":"2.5.1"}""", "application/json")
                else -> HttpResult(200, "{}", "application/json")
            }
        }

        override suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult {
            urls += url
            if (url.endsWith("/prompt")) promptBodies += body
            val payload = if (url.endsWith("/session") && !url.contains("/session/")) {
                """{"id":"s1"}"""
            } else {
                "{}"
            }
            return HttpResult(200, payload, "application/json")
        }

        override fun sseLines(url: String, headers: Map<String, String>): Flow<String> = flow {
            urls += url
            for (frame in frames) {
                for (line in frame) emit(line)
            }
        }
    }

    private val adaptersToShutdown = mutableListOf<OpenCodeAdapter>()

    @After
    fun tearDown() {
        adaptersToShutdown.forEach { adapter -> runBlocking { adapter.shutdown() } }
        adaptersToShutdown.clear()
    }

    private fun newAdapter(transport: HttpTransport): OpenCodeAdapter {
        val adapter = OpenCodeAdapter(
            paths = fakePaths,
            engine = EngineChoice.SHROOT,
            vault = vault,
            transport = transport,
            spawn = { _: ContainerCommand -> ProcessBuilder("sleep", "300").start() },
            killStaleServes = {},
        )
        adaptersToShutdown += adapter
        return adapter
    }

    @Test
    fun `hi produces visible streaming assistant text over the v2 5 1 wire`() = runBlocking {
        val transport = V2Transport(
            frames = listOf(
                v2Frame("server.connected", "{}"),
                v2Frame(
                    "session.text.started",
                    """{"sessionID":"s1","assistantMessageID":"m1","tool":"chat"}""",
                ),
                v2Frame(
                    "session.text.delta",
                    """{"sessionID":"s1","assistantMessageID":"m1","partID":"p1","delta":"Hello"}""",
                ),
                v2Frame(
                    "session.text.delta",
                    """{"sessionID":"s1","assistantMessageID":"m1","partID":"p1","delta":" from opencode!"}""",
                ),
                // Snapshot of the FULL text — reconcile must not duplicate it.
                v2Frame(
                    "session.text.ended",
                    """{"sessionID":"s1","assistantMessageID":"m1","text":"Hello from opencode!"}""",
                ),
                v2Frame("session.idle", """{"sessionID":"s1"}"""),
            ),
        )
        val adapter = newAdapter(transport)
        val chat = ChatController(this)

        val sid = adapter.newSession("/workspace/project")
        chat.attach(adapter, sid)
        assertTrue("turn must dispatch", chat.send(OutgoingTurn("hi")))

        withTimeout(15_000) { chat.state.first { !it.streaming } }

        val state = chat.state.value
        val assistant = state.items.filterIsInstance<AssistantMessage>().single()
        assertEquals(
            "deltas stream visibly and the .ended snapshot never duplicates",
            "Hello from opencode!",
            assistant.text,
        )
        assertTrue("turn must finish (session.idle -> Completed)", assistant.done)
        // Strict v2.5.1 prompt contract: exactly {"text": ...}.
        assertEquals("""{"text":"hi"}""", transport.promptBodies.single())
        // The SSE bus rode the same /api prefix as everything else.
        assertTrue(transport.urls.any { it.endsWith("/api/event") })
        assertFalse("no error card on a clean turn", state.items.any { it is ErrorCard })
    }

    @Test
    fun `execution failed is visible and idle can not mask it as success`() = runBlocking {
        val transport = V2Transport(
            frames = listOf(
                v2Frame("server.connected", "{}"),
                v2Frame(
                    "session.execution.failed",
                    """{"sessionID":"s1","error":{"type":"api","message":"HTTP 402 payment required"}}""",
                ),
                // The server still closes the turn — must NOT flip to success.
                v2Frame("session.idle", """{"sessionID":"s1"}"""),
            ),
        )
        val adapter = newAdapter(transport)
        val chat = ChatController(this)

        val sid = adapter.newSession("/workspace/project")
        chat.attach(adapter, sid)
        assertTrue(chat.send(OutgoingTurn("hi")))

        withTimeout(15_000) { chat.state.first { !it.streaming } }

        val state = chat.state.value
        val error = state.items.filterIsInstance<ErrorCard>().singleOrNull()
        assertTrue("execution failure must be a VISIBLE error card", error != null)
        assertTrue(
            "the server's exact error text must reach the feed",
            error!!.detail.contains("payment required"),
        )
        assertEquals(
            "exactly one failure card — idle must not add a success",
            1,
            state.items.filterIsInstance<ErrorCard>().size,
        )
    }
}
