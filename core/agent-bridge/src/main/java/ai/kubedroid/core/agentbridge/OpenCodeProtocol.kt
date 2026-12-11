package ai.kubedroid.core.agentbridge

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Pure OpenCode wire logic (RESEARCH §5a): server prefix probe, Basic auth,
 * the upstream FREE-model rule, prompt bodies, and model-list parsing.
 * Nothing here touches the network — [OpenCodeAdapter] does that.
 */
object OpenCodeProtocol {
    const val USERNAME = "opencode"
    const val DEFAULT_PORT = 4096

    fun basicAuth(password: String): String {
        val token = java.util.Base64.getEncoder()
            .encodeToString("$USERNAME:$password".toByteArray(Charsets.UTF_8))
        return "Basic $token"
    }

    fun authHeaders(password: String): Map<String, String> =
        mapOf("Authorization" to basicAuth(password), "Content-Type" to "application/json")

    /**
     * RESEARCH §5a discrepancy: docs show unprefixed paths, openapi.json
     * nests everything under `/api`. Probe both once per boot and cache the
     * winner. Returns "" (unprefixed) or "/api", or null if neither answered.
     */
    fun pickPrefix(unprefixedStatus: Int, prefixedStatus: Int): String? = when {
        unprefixedStatus in 200..299 -> ""
        prefixedStatus in 200..299 -> "/api"
        else -> null
    }

    /** Upstream rule from `DialogFreeModels`: non-empty cost, every input == 0. */
    fun isFree(cost: JsonElement?): Boolean {
        val costs = cost as? JsonArray ?: return false
        if (costs.isEmpty()) return false
        return costs.all { entry ->
            val input = (entry as? JsonObject)?.get("input") as? JsonPrimitive
            input != null && !input.isString && input.content.toIntOrNull() == 0
        }
    }

    /**
     * `POST /session/:id/prompt_async` body. `agent` carries BUILD|PLAN;
     * `model` is omitted for the server default; `effort` is passed through
     * for engines that accept it (unknown fields are ignored upstream).
     */
    fun promptBody(
        text: String,
        model: ModelRef?,
        effort: ReasoningEffort?,
        mode: AgentMode,
    ): String = buildString {
        append("{\"parts\":[{\"type\":\"text\",\"text\":")
        append(jsonString(text))
        append("}]")
        append(",\"agent\":").append(jsonString(mode.name.lowercase()))
        if (model != null) {
            append(",\"model\":{\"provider\":").append(jsonString(model.provider))
            append(",\"id\":").append(jsonString(model.id)).append('}')
        }
        if (effort != null && effort != ReasoningEffort.OFF) {
            append(",\"effort\":").append(jsonString(effort.id))
        }
        append('}')
    }

    /**
     * Accepts both shapes seen in the wild:
     *  - `{providers:{name:{models:{id:{name,cost}}}}}` (config/providers)
     *  - `{providers:[{id,models:[{id,name,cost}]}]}` (provider listing)
     * plus a bare `{models:{...}}` object. Returns models sorted by provider
     * and display name so the picker never reorders between refreshes.
     */
    fun parseModels(root: JsonElement): List<ModelRef> {
        val found = LinkedHashMap<String, ModelRef>()
        collectModels(root, defaultProvider = "", into = found)
        return found.values.sortedWith(compareBy({ it.provider }, { it.displayName }))
    }

    private fun collectModels(
        element: JsonElement,
        defaultProvider: String,
        into: MutableMap<String, ModelRef>,
    ) {
        if (element !is JsonObject) return
        val providers = element["providers"]
        when (providers) {
            is JsonObject -> for ((name, value) in providers) {
                collectModels(value, name, into)
            }
            is JsonArray -> for (value in providers) {
                val obj = value as? JsonObject ?: continue
                val name = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: defaultProvider
                collectModels(obj, name, into)
            }
            else -> Unit
        }
        val models = element["models"]
        when (models) {
            is JsonObject -> for ((id, value) in models) {
                val obj = value as? JsonObject ?: continue
                addModel(obj, id, defaultProvider, into)
            }
            is JsonArray -> for (value in models) {
                val obj = value as? JsonObject ?: continue
                val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: continue
                addModel(obj, id, defaultProvider, into)
            }
            else -> Unit
        }
        if (providers == null && models == null) {
            for ((key, value) in element) {
                if (value is JsonObject && (value["models"] != null || value["cost"] != null)) {
                    val provider = key.takeIf { it != "default" } ?: defaultProvider
                    collectModels(value, provider, into)
                }
            }
        }
    }

    private fun addModel(
        obj: JsonObject,
        id: String,
        defaultProvider: String,
        into: MutableMap<String, ModelRef>,
    ) {
        val provider = (obj["provider"] as? JsonPrimitive)?.contentOrNull ?: defaultProvider
        val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: id
        into.putIfAbsent(
            "$provider/$id",
            ModelRef(
                provider = provider,
                id = id,
                displayName = name,
                isFree = isFree(obj["cost"]),
                contextWindow = (obj["contextWindow"] as? JsonPrimitive)
                    ?.contentOrNull?.toLongOrNull(),
                reasoning = (obj["reasoning"] as? JsonPrimitive)?.contentOrNull == "true",
            ),
        )
    }

    private fun MutableMap<String, ModelRef>.putIfAbsent(key: String, value: ModelRef) {
        if (!containsKey(key)) put(key, value)
    }

    fun jsonString(value: String): String {
        val escaped = buildString(value.length + 8) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    '\b' -> append("\\b")
                    else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
                }
            }
        }
        return "\"$escaped\""
    }
}
