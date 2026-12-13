package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.InMemorySecretVault
import ai.kubedroid.core.data.VaultKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2 device contract (video_1.mp4 01:20–01:34): the picker must show
 * the REAL models the user's key/plan can call — parsed from each
 * provider's live `/models` payload — with a visible failure status +
 * Retry (never silently fake hardcoded lists).
 */
class LiveModelCatalogTest {

    /** Real-shaped Google v1beta list payload. */
    private val googleBody = """
        {"models":[
          {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash",
           "inputTokenLimit":1048576,"supportedGenerationMethods":["generateContent","countTokens"]},
          {"name":"models/gemini-3.5-flash-thinking","displayName":"Gemini 3.5 Flash Thinking",
           "inputTokenLimit":1048576,"supportedGenerationMethods":["generateContent"]},
          {"name":"models/text-embedding-004","displayName":"Text Embedding",
           "inputTokenLimit":2048,"supportedGenerationMethods":["embedContent"]}
        ]}
    """.trimIndent()

    private val openaiBody = """
        {"object":"list","data":[
          {"id":"gpt-5.2","object":"model","owned_by":"openai"},
          {"id":"text-embedding-3-small","object":"model","owned_by":"openai"},
          {"id":"o4-mini-reasoning","object":"model","owned_by":"openai"}
        ]}
    """.trimIndent()

    private val anthropicBody = """
        {"data":[
          {"id":"claude-sonnet-4-5","type":"model","display_name":"Claude Sonnet 4.5","context_window":200000},
          {"id":"claude-opus-4-1","type":"model","display_name":"Claude Opus 4.1","context_window":200000}
        ],"has_more":false}
    """.trimIndent()

    @After
    fun tearDown() {
        LiveModelCatalog.reset()
    }

    @Test
    fun `google parser keeps only generateContent models with real limits`() {
        val models = LiveModelCatalog.parseGoogleModels(googleBody, "Gemini (API)")
        assertEquals(listOf("gemini-2.5-flash", "gemini-3.5-flash-thinking"), models.map { it.id })
        val flash = models.first { it.id == "gemini-2.5-flash" }
        assertEquals("Gemini 2.5 Flash", flash.displayName)
        assertEquals(1_048_576L, flash.contextWindow)
        assertFalse(flash.reasoning)
        val thinking = models.first { it.id == "gemini-3.5-flash-thinking" }
        assertTrue(thinking.reasoning)
        assertEquals("Gemini (API)", thinking.groupLabel)
        assertEquals(AuthSource.API_KEY, thinking.authSource)
        assertEquals(EngineId.OPENCODE, thinking.engine)
    }

    @Test
    fun `openai style parser strips embeddings and keeps ids`() {
        val models = LiveModelCatalog.parseOpenAiStyleModels(openaiBody, "openai", "OpenAI (API)")
        assertEquals(listOf("gpt-5.2", "o4-mini-reasoning"), models.map { it.id })
        assertTrue(models.first { it.id == "o4-mini-reasoning" }.reasoning)
        assertFalse(models.first { it.id == "gpt-5.2" }.reasoning)
    }

    @Test
    fun `anthropic parser reads display names and context windows`() {
        val models = LiveModelCatalog.parseAnthropicModels(anthropicBody, "Anthropic (API)")
        assertEquals(2, models.size)
        val sonnet = models.first { it.id == "claude-sonnet-4-5" }
        assertEquals("Claude Sonnet 4.5", sonnet.displayName)
        assertEquals(200_000L, sonnet.contextWindow)
        assertTrue(sonnet.reasoning)
    }

    private class ScriptedTransport(
        private val responses: Map<String, HttpResult>,
    ) : HttpTransport {
        val urls = mutableListOf<String>()
        override suspend fun get(url: String, headers: Map<String, String>): HttpResult {
            urls += url
            for ((needle, result) in responses) {
                if (url.contains(needle)) return result
            }
            return HttpResult(404, "{}", "application/json")
        }

        override suspend fun post(url: String, headers: Map<String, String>, body: String) =
            HttpResult(404, "{}")

        override fun sseLines(url: String, headers: Map<String, String>): Flow<String> = flowOf()
    }

    @Test
    fun `refresh fetches the live catalog with the configured key and caches it`() = runBlocking {
        val vault = InMemorySecretVault().apply {
            runBlocking { set(VaultKeys.GEMINI_API_KEY, "real-key-123") }
        }
        val transport = ScriptedTransport(
            mapOf("generativelanguage.googleapis.com" to HttpResult(200, googleBody, "application/json")),
        )
        val models = LiveModelCatalog.refresh(vault, transport)
        assertTrue(models.any { it.id == "gemini-2.5-flash" })
        assertTrue(
            "the live request must carry the real key",
            transport.urls.any { it.contains("key=real-key-123") },
        )
        assertNotNull(LiveModelCatalog.cached("google"))
        assertEquals(null, LiveModelCatalog.statusLine())
    }

    @Test
    fun `a failed refresh keeps the last good list and reports HTTP status`() = runBlocking {
        val vault = InMemorySecretVault().apply {
            runBlocking { set(VaultKeys.GEMINI_API_KEY, "expired-key") }
        }
        // First: a successful live fetch caches the real list.
        val ok = ScriptedTransport(
            mapOf("generativelanguage.googleapis.com" to HttpResult(200, googleBody, "application/json")),
        )
        LiveModelCatalog.refresh(vault, ok)
        assertNotNull(LiveModelCatalog.cached("google"))

        // Then: the key is revoked — 401. Cache must survive + status shows.
        val bad = ScriptedTransport(
            mapOf(
                "generativelanguage.googleapis.com" to
                    HttpResult(401, """{"error":{"message":"API key not valid"}}""", "application/json"),
            ),
        )
        val models = LiveModelCatalog.refresh(vault, bad)
        assertTrue(
            "cached list must be retained after a failed refresh",
            LiveModelCatalog.cached("google")!!.any { it.id == "gemini-2.5-flash" },
        )
        val status = LiveModelCatalog.statusLine()
        assertNotNull(status)
        assertTrue("status must name the HTTP failure: $status", status!!.contains("HTTP 401"))
        assertTrue("status must be the mandated wording: $status", status.contains("Could not refresh"))
        // Combined result falls back to the cache, never to fakes.
        assertTrue("stale-but-real cache must ship, got $models", models.any { it.id == "gemini-2.5-flash" })
    }

    @Test
    fun `no configured key means no fake entries and no status`() = runBlocking {
        LiveModelCatalog.reset()
        val models = LiveModelCatalog.refresh(InMemorySecretVault(), ScriptedTransport(emptyMap()))
        assertTrue(models.isEmpty())
        assertEquals(null, LiveModelCatalog.statusLine())
    }
}
