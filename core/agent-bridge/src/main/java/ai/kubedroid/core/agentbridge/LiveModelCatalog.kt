package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.SecretVault
import ai.kubedroid.core.data.VaultKeys
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * P2 device (video_1.mp4 01:20–01:34): the picker showed ONLY stale
 * hardcoded `Gemini 2.5 Flash/Pro` instead of the models the user's
 * real key/plan can call. Live catalogs now come straight from each
 * provider's `/models` endpoint with the configured credential; the
 * bundled list survives only as a fallback while a fetch fails, and a
 * visible status line + Retry replaces silent lying.
 *
 * The last SUCCESSFUL list per provider is cached in-process, so a
 * failed refresh keeps showing the previous real list instead of
 * dropping to fakes.
 */
object LiveModelCatalog {

    data class Status(val provider: String, val message: String)

    private val cache = ConcurrentHashMap<String, List<ModelRef>>()
    private val errors = ConcurrentHashMap<String, Status>()

    /** Last successful live list for [provider], if any. */
    fun cached(provider: String): List<ModelRef>? = cache[provider]

    /** Visible failure line, e.g. `Could not refresh Gemini models: HTTP 401`. */
    fun statusLine(): String? =
        errors.values.joinToString(" · ") { it.message }.ifBlank { null }

    /** Test seam: drop all cached lists and errors. */
    fun reset() {
        cache.clear()
        errors.clear()
    }

    private data class Endpoint(
        val provider: String,
        val url: (String) -> String,
        val headers: (String) -> Map<String, String>,
        val groupLabel: String,
        val parse: (String) -> List<ModelRef>,
    )

    private fun bearer(key: String) = mapOf("Authorization" to "Bearer $key")

    private fun endpoints(): List<Endpoint> = listOf(
        Endpoint(
            provider = "google",
            url = { key -> "https://generativelanguage.googleapis.com/v1beta/models?key=$key" },
            headers = { emptyMap() },
            groupLabel = "Gemini (API)",
            parse = { body -> parseGoogleModels(body, "Gemini (API)") },
        ),
        Endpoint(
            provider = "openai",
            url = { "https://api.openai.com/v1/models" },
            headers = { key -> bearer(key) },
            groupLabel = "OpenAI (API)",
            parse = { body -> parseOpenAiStyleModels(body, "openai", "OpenAI (API)") },
        ),
        Endpoint(
            provider = "deepseek",
            url = { "https://api.deepseek.com/v1/models" },
            headers = { key -> bearer(key) },
            groupLabel = "DeepSeek (API)",
            parse = { body -> parseOpenAiStyleModels(body, "deepseek", "DeepSeek (API)") },
        ),
        Endpoint(
            provider = "openrouter",
            url = { "https://openrouter.ai/api/v1/models" },
            headers = { key -> bearer(key) },
            groupLabel = "OpenRouter (API)",
            parse = { body -> parseOpenAiStyleModels(body, "openrouter", "OpenRouter (API)") },
        ),
        Endpoint(
            provider = "anthropic",
            url = { "https://api.anthropic.com/v1/models" },
            headers = { key ->
                mapOf(
                    "x-api-key" to key,
                    "anthropic-version" to "2023-06-01",
                )
            },
            groupLabel = "Anthropic (API)",
            parse = { body -> parseAnthropicModels(body, "Anthropic (API)") },
        ),
    )

    private fun vaultKeyFor(provider: String): String? = when (provider) {
        "google" -> VaultKeys.GEMINI_API_KEY
        "openai" -> VaultKeys.OPENAI_API_KEY
        "deepseek" -> VaultKeys.DEEPSEEK_API_KEY
        "openrouter" -> VaultKeys.OPENROUTER_API_KEY
        "anthropic" -> VaultKeys.ANTHROPIC_API_KEY
        else -> null
    }

    /**
     * Refreshes every configured provider's LIVE catalog. Returns the
     * combined live list (cached on success, previous cache retained on
     * failure with an error status recorded for the UI).
     */
    suspend fun refresh(
        vault: SecretVault,
        transport: HttpTransport = UrlHttpTransport(),
    ): List<ModelRef> {
        val out = LinkedHashMap<String, ModelRef>()
        // On a failed refresh the LAST GOOD list still ships (stale but
        // real) — never a hardcoded fake.
        val retainCached: (String) -> Unit = { provider ->
            for (model in cache[provider].orEmpty()) {
                out.putIfAbsent("${model.provider}/${model.id}", model)
            }
        }
        for (endpoint in endpoints()) {
            val key = vaultKeyFor(endpoint.provider)?.let { vault.get(it) }
            if (key.isNullOrBlank()) {
                errors.remove(endpoint.provider)
                continue
            }
            val result = runCatching {
                transport.get(endpoint.url(key), endpoint.headers(key))
            }.getOrNull()
            if (result == null) {
                errors[endpoint.provider] = Status(
                    endpoint.provider,
                    "Could not refresh ${endpoint.groupLabel} models: network error",
                )
                retainCached(endpoint.provider)
                continue
            }
            if (result.status !in 200..299) {
                errors[endpoint.provider] = Status(
                    endpoint.provider,
                    "Could not refresh ${endpoint.groupLabel} models: HTTP ${result.status}",
                )
                retainCached(endpoint.provider)
                continue
            }
            val parsed = runCatching { endpoint.parse(result.body) }.getOrNull()
            if (parsed == null || parsed.isEmpty()) {
                errors[endpoint.provider] = Status(
                    endpoint.provider,
                    "Could not refresh ${endpoint.groupLabel} models: empty or invalid catalog",
                )
                retainCached(endpoint.provider)
                continue
            }
            cache[endpoint.provider] = parsed
            errors.remove(endpoint.provider)
            for (model in parsed) out.putIfAbsent("${model.provider}/${model.id}", model)
        }
        // OpenAI-compatible CUSTOM endpoint (base URL + /models).
        refreshCustomOpenAi(vault, transport, out)
        return out.values.toList()
    }

    private suspend fun refreshCustomOpenAi(
        vault: SecretVault,
        transport: HttpTransport,
        out: MutableMap<String, ModelRef>,
    ) {
        val key = vault.get(VaultKeys.CUSTOM_OPENAI_API_KEY)
        val baseUrl = vault.get(VaultKeys.CUSTOM_OPENAI_BASE_URL)
        if (key.isNullOrBlank() || baseUrl.isNullOrBlank()) {
            errors.remove("custom")
            return
        }
        val url = baseUrl.trimEnd('/') + "/models"
        val result = runCatching { transport.get(url, bearer(key)) }.getOrNull()
        if (result == null) {
            errors["custom"] = Status("custom", "Could not refresh Custom models: network error")
            for (model in cache["custom"].orEmpty()) out.putIfAbsent("${model.provider}/${model.id}", model)
            return
        }
        if (result.status !in 200..299) {
            errors["custom"] = Status("custom", "Could not refresh Custom models: HTTP ${result.status}")
            for (model in cache["custom"].orEmpty()) out.putIfAbsent("${model.provider}/${model.id}", model)
            return
        }
        val parsed = runCatching {
            parseOpenAiStyleModels(result.body, "custom", "Custom (API)")
        }.getOrDefault(emptyList())
        if (parsed.isEmpty()) {
            errors["custom"] = Status("custom", "Could not refresh Custom models: empty catalog")
            return
        }
        cache["custom"] = parsed
        errors.remove("custom")
        for (model in parsed) out.putIfAbsent("${model.provider}/${model.id}", model)
    }

    // ------------------------------------------------------------ parsers

    private fun apiModel(
        provider: String,
        id: String,
        displayName: String,
        groupLabel: String,
        contextWindow: Long?,
        reasoning: Boolean,
    ) = ModelRef(
        provider = provider,
        id = id,
        displayName = displayName,
        isFree = false,
        contextWindow = contextWindow,
        reasoning = reasoning,
        engine = EngineId.OPENCODE,
        authSource = AuthSource.API_KEY,
        groupLabel = groupLabel,
    )

    /**
     * `GET https://generativelanguage.googleapis.com/v1beta/models`
     * (real payload shape):
     * `{"models":[{"name":"models/gemini-2.5-flash","displayName":"…",
     * "inputTokenLimit":1048576,
     * "supportedGenerationMethods":["generateContent"]}]}`.
     */
    fun parseGoogleModels(body: String, groupLabel: String): List<ModelRef> {
        val root = Json.parseToJsonElement(body).jsonObject
        val models = root["models"] as? JsonArray ?: return emptyList()
        val out = mutableListOf<ModelRef>()
        for (element in models) {
            val obj = element as? JsonObject ?: continue
            val methods = obj["supportedGenerationMethods"] as? JsonArray
            val supportsGenerate = methods == null || methods.any { method ->
                (method as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content == "generateContent"
            }
            if (!supportsGenerate) continue
            val rawName = obj["name"]?.jsonPrimitive?.content ?: continue
            val id = rawName.removePrefix("models/")
            val displayName = obj["displayName"]?.jsonPrimitive?.content ?: id
            val context = obj["inputTokenLimit"]?.jsonPrimitive?.content?.toLongOrNull()
            out += apiModel(
                provider = "google",
                id = id,
                displayName = displayName,
                groupLabel = groupLabel,
                contextWindow = context,
                reasoning = id.contains("thinking") || displayName.contains("Thinking"),
            )
        }
        return out
    }

    /** OpenAI-style `{"data":[{"id":"…"}]}` (OpenAI/DeepSeek/OpenRouter/Custom). */
    fun parseOpenAiStyleModels(body: String, provider: String, groupLabel: String): List<ModelRef> {
        val root = Json.parseToJsonElement(body).jsonObject
        val data = root["data"] as? JsonArray ?: return emptyList()
        val out = mutableListOf<ModelRef>()
        for (element in data) {
            val obj = element as? JsonObject ?: continue
            val id = obj["id"]?.jsonPrimitive?.content ?: continue
            if (id.contains("embedding") || id.contains("whisper") || id.contains("tts")) continue
            out += apiModel(
                provider = provider,
                id = id,
                displayName = id,
                groupLabel = groupLabel,
                contextWindow = null,
                reasoning = id.contains("reasoner") ||
                    id.contains("reasoning") ||
                    id.contains("thinking"),
            )
        }
        return out
    }

    /** Anthropic `{"data":[{"id","display_name","context_window"}]}`. */
    fun parseAnthropicModels(body: String, groupLabel: String): List<ModelRef> {
        val root = Json.parseToJsonElement(body).jsonObject
        val data = root["data"] as? JsonArray ?: return emptyList()
        val out = mutableListOf<ModelRef>()
        for (element in data) {
            val obj = element as? JsonObject ?: continue
            val id = obj["id"]?.jsonPrimitive?.content ?: continue
            val displayName = obj["display_name"]?.jsonPrimitive?.content ?: id
            val context = obj["context_window"]?.jsonPrimitive?.content?.toLongOrNull()
            out += apiModel(
                provider = "anthropic",
                id = id,
                displayName = displayName,
                groupLabel = groupLabel,
                contextWindow = context,
                reasoning = true,
            )
        }
        return out
    }
}
