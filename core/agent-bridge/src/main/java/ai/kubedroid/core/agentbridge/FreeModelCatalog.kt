package ai.kubedroid.core.agentbridge

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * OpenCode's free, no-login model catalog (Phase C1).
 *
 * `GET https://opencode.ai/inference/v1/models` works out of the box —
 * no API key, no account — and the lineup rotates every few weeks.
 * Only entries whose text input price is exactly 0 are surfaced (the
 * upstream rule), tagged [PROVIDER] and [ModelRef.isFree] so the picker
 * can group them under FREE. Parsing is defensive: a rotating upstream
 * shape must degrade to "fewer free models", never to a crash.
 */
object FreeModelCatalog {
    const val ENDPOINT = "https://opencode.ai/inference/v1/models"
    const val PROVIDER = "OpenCode Free"
    private const val TIMEOUT_MS = 8_000

    /** Generic fallback ladder when a reasoning model declares no levels. */
    private val GENERIC_EFFORTS = listOf("off", "low", "medium", "high", "max")

    /** Blocking network fetch — call from Dispatchers.IO. */
    fun fetch(): List<ModelRef> {
        val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.requestMethod = "GET"
            val code = connection.responseCode
            if (code !in 200..299) return emptyList()
            parse(connection.inputStream.readBytes().decodeToString())
        } finally {
            connection.disconnect()
        }
    }

    /** Pure parser — unit tested against pinned catalog fixtures. */
    fun parse(json: String): List<ModelRef> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
        val array: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> listOf("data", "models", "items")
                .firstNotNullOfOrNull { key -> root[key] as? JsonArray }
                ?: return emptyList()
            else -> return emptyList()
        }
        val out = mutableListOf<ModelRef>()
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val id = obj.str("id") ?: obj.str("model") ?: continue
            val name = obj.str("name") ?: id.substringAfterLast('/')
            val price = obj.freeTextInputPrice() ?: continue
            if (!price) continue // paid entry — not part of the free catalog
            val provider = obj.str("provider")
                ?: id.substringBefore('/', missingDelimiterValue = "").ifBlank { PROVIDER }
            val reasoningNode = obj.reasoningNode()
            out += ModelRef(
                provider = if (provider.equals("opencode", ignoreCase = true)) PROVIDER else provider,
                id = id,
                displayName = name,
                isFree = true,
                contextWindow = obj.contextWindow(),
                reasoning = reasoningNode?.bool("supported") ?: obj.bool("reasoning") ?: false,
                reasoningEfforts = reasoningEfforts(obj, reasoningNode),
                sourceEngine = EngineId.OPENCODE,
            )
        }
        return out
    }

    /**
     * The Thinking pill contract: null = hide (no reasoning support);
     * otherwise the EXACT levels the model declares (never a hardcoded
     * ladder when metadata exists).
     */
    fun thinkingLevels(model: ModelRef): List<String>? = when {
        // P0-6: DECLARED levels win even when the `reasoning` capability
        // flag came back false/absent — dropping them here is exactly how
        // Flint's off/low/medium/high/max ladder vanished between the
        // picker and the composer.
        model.reasoningEfforts.isNotEmpty() -> model.reasoningEfforts
        model.reasoning -> GENERIC_EFFORTS
        else -> null
    }

    /** Next level in the model's own ladder (wraps); unknown -> first. */
    fun nextLevel(levels: List<String>, current: String): String {
        if (levels.isEmpty()) return current
        if (!levels.contains(current)) return levels.first()
        val index = levels.indexOf(current)
        return levels[(index + 1) % levels.size]
    }

    // ----------------------------------------------------------- parsing
    private fun JsonObject.str(key: String): String? =
        this[key]?.let { it as? kotlinx.serialization.json.JsonPrimitive }?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

    private fun JsonObject.reasoningNode(): JsonObject? {
        val caps = this["capabilities"] as? JsonObject ?: return null
        return caps["reasoning"] as? JsonObject
    }

    /** cost.text.input.price == 0 (number or string) — the free rule. */
    private fun JsonObject.freeTextInputPrice(): Boolean? {
        val cost = this["cost"] as? JsonObject ?: return null
        val text = cost["text"] as? JsonObject ?: return null
        val input = text["input"] as? JsonObject ?: return null
        val price = input["price"] ?: return null
        val primitive = price as? kotlinx.serialization.json.JsonPrimitive ?: return null
        val value = primitive.contentOrNull?.toDoubleOrNull() ?: return null
        return value == 0.0
    }

    private fun JsonObject.contextWindow(): Long? {
        for (key in listOf("context_window", "contextLength", "ctx")) {
            val candidate = (this[key] as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull
                ?.toLongOrNull()
            if (candidate != null) return candidate
        }
        val limit = this["limit"] as? JsonObject ?: return null
        return (limit["context"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.contentOrNull
            ?.toLongOrNull()
    }

    private fun reasoningEfforts(obj: JsonObject, reasoningNode: JsonObject?): List<String> {
        val fromCaps = reasoningNode?.stringArray("effort")
            ?: reasoningNode?.stringArray("efforts")
        if (fromCaps != null) return fromCaps
        val options = obj["reasoning_options"] as? JsonArray ?: return emptyList()
        for (option in options) {
            val entry = option as? JsonObject ?: continue
            val values = entry.stringArray("values")
            if (values != null) return values
        }
        return emptyList()
    }

    private fun JsonObject.stringArray(key: String): List<String>? {
        val array = this[key] as? JsonArray ?: return null
        return array.mapNotNull { element ->
            (element as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        }.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
    }
}
