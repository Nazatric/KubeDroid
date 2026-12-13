package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.sandbox.ContainerCommand
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2 device contract (video_1.mp4 00:54): OpenCode v2.5.1 wraps REST
 * JSON in `{"data": ...}` — session creation died with
 * `POST /session response has no id`, model discovery saw an empty
 * catalog ("This engine reported no models") and every model tap
 * failed. These tests feed the EXACT verbatim device payload and
 * wrapped provider/model/prompt responses through the real adapter.
 */
class OpenCodeDataEnvelopeTest {

    /** The exact on-device failure payload (video_1.mp4 00:54). */
    private val deviceSession = """{"data":{"id":"ses_49191e136ffceUeUqEDighy9K","projectID":"cd31f2124f235bc0556ebda23ab6eff6bdc91712","cost":0,"token":{"input":0,"output":0,"reasoning":0,"cache":{"read":0,"write":0}},"time":{"created":1797148647121,"updated":1797148647121},"location":{"directory":"/root"}}}"""

    private val fakePaths = SandboxPaths(
        root = File("/tmp/kd-envelope/root"),
        rootfs = File("/tmp/kd-envelope/rootfs"),
        downloads = File("/tmp/kd-envelope/downloads"),
        shrootLibrary = File("/tmp/kd-envelope/shroot"),
        runtimeLib = File("/tmp/kd-envelope/runtime"),
        tmp = File("/tmp/kd-envelope/tmp"),
        nativeLibDir = File("/tmp/kd-envelope/native"),
    )

    private val vault = InMemorySecretVault().apply {
        runBlocking { set(VaultKeys.OPENCODE_SERVER_PASSWORD, "pw") }
    }

    private class EnvelopeTransport(private val frames: List<List<String>>) : HttpTransport {
        val posts = mutableListOf<String>()

        override suspend fun get(url: String, headers: Map<String, String>): HttpResult = when {
            url.endsWith("/api/info") ->
                HttpResult(200, """{"data":{"version":"2.5.1"}}""", "application/json")
            url.endsWith("/provider") ->
                HttpResult(
                    200,
                    """{"data":{"providers":{"google":{"models":{
                        "gemini-3.5-flash":{"name":"Gemini 3.5 Flash"}
                    }}}}}""",
                    "application/json",
                )
            url.endsWith("/config/providers") ->
                HttpResult(200, """{"data":{"providers":{}}}""", "application/json")
            url.endsWith("/model") ->
                HttpResult(200, """{"data":{"providers":{}}}""", "application/json")
            else -> HttpResult(404, "{}", "application/json")
        }

        override suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult {
            posts += url
            return when {
                url.endsWith("/session") && !url.contains("/session/") ->
                    HttpResult(200, deviceSessionBody, "application/json")
                url.endsWith("/prompt") ->
                    HttpResult(200, """{"data":{"info":{}}}""", "application/json")
                else -> HttpResult(200, """{"data":{}}""", "application/json")
            }
        }

        override fun sseLines(url: String, headers: Map<String, String>): Flow<String> = flow {
            for (frame in frames) for (line in frame) emit(line)
        }

        companion object {
            /** Injected so the instance can carry the verbatim payload. */
            var deviceSessionBody: String = "{}"
        }
    }

    private val adaptersToShutdown = mutableListOf<OpenCodeAdapter>()

    @After
    fun tearDown() {
        adaptersToShutdown.forEach { adapter -> runBlocking { adapter.shutdown() } }
        adaptersToShutdown.clear()
        EnvelopeTransport.deviceSessionBody = "{}"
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

    private fun v2Frame(type: String, dataJson: String): List<String> = listOf(
        "event: $type",
        """data: {"id":"e","created":1,"type":"$type","location":"session","data":$dataJson}""",
        "",
    )

    @Test
    fun `unwrapData unwraps the verbatim device session payload`() {
        val parsed = Json.parseToJsonElement(deviceSession)
        val unwrapped = OpenCodeProtocol.unwrapData(parsed).jsonObject
        assertEquals("ses_49191e136ffceUeUqEDighy9K", unwrapped["id"]?.jsonPrimitive?.content)
        // Non-wrapped responses pass through untouched.
        val plain = Json.parseToJsonElement("""{"id":"plain"}""")
        assertEquals(plain, OpenCodeProtocol.unwrapData(plain))
        // Repeated wrappers unwrap all the way down.
        val nested = Json.parseToJsonElement("""{"data":{"data":{"id":"deep"}}}""")
        assertEquals("deep", OpenCodeProtocol.unwrapData(nested).jsonObject["id"]?.jsonPrimitive?.content)
    }

    @Test
    fun `session creation succeeds with the verbatim wrapped device payload`() = runBlocking {
        EnvelopeTransport.deviceSessionBody = deviceSession
        val transport = EnvelopeTransport(emptyList())
        val adapter = newAdapter(transport)
        val sid = withTimeout(30_000) { adapter.newSession("/workspace/project") }
        assertEquals("ses_49191e136ffceUeUqEDighy9K", sid)
    }

    @Test
    fun `model discovery unwraps the wrapped provider catalog`() = runBlocking {
        EnvelopeTransport.deviceSessionBody = deviceSession
        val adapter = newAdapter(EnvelopeTransport(emptyList()))
        val models = withTimeout(30_000) { adapter.listModels() }
        assertTrue(
            "wrapped /provider must yield real models, got $models",
            models.any { it.id.contains("gemini-3.5-flash") },
        )
    }

    @Test
    fun `prompt and selection succeed and the reply streams once`() = runBlocking {
        EnvelopeTransport.deviceSessionBody = deviceSession
        val frames = listOf(
            v2Frame("server.connected", "{}"),
            v2Frame(
                "session.text.started",
                """{"sessionID":"ses_49191e136ffceUeUqEDighy9K","assistantMessageID":"m1","tool":"chat"}""",
            ),
            v2Frame(
                "session.text.delta",
                """{"sessionID":"ses_49191e136ffceUeUqEDighy9K","assistantMessageID":"m1","partID":"p1","delta":"Hello"}""",
            ),
            v2Frame(
                "session.text.ended",
                """{"sessionID":"ses_49191e136ffceUeUqEDighy9K","assistantMessageID":"m1","text":"Hello"}""",
            ),
            v2Frame("session.idle", """{"sessionID":"ses_49191e136ffceUeUqEDighy9K"}"""),
        )
        val transport = EnvelopeTransport(frames)
        val adapter = newAdapter(transport)
        val sid = adapter.newSession("/workspace/project")
        val events = withTimeout(30_000) {
            adapter.send(sid, "hi", null, null, AgentMode.BUILD).toList()
        }
        assertTrue("must emit Started, got $events", events.any { it is AgentEvent.Started })
        val text = events.filterIsInstance<AgentEvent.TextDelta>().joinToString("") { it.text }
        assertEquals("Hello", text)
        assertTrue(
            "must complete without error, got $events",
            events.none { it is AgentEvent.Failed },
        )
        // The prompt rode the wrapped response without complaint.
        assertTrue(transport.posts.any { it.endsWith("/prompt") })
    }
}
