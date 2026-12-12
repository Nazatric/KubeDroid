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
     * `POST /session/:id/prompt` body for OpenCode v2.5.1 — verified against
     * the shipped `openapi.json` (PromptInput, `additionalProperties:false`)
     * and the published `@opencode/cli` 2.5.1 binary:
     *
     *  - the endpoint is `/prompt`, **not** `prompt_async` (removed; `/prompt`
     *    already returns as soon as the message is queued — it IS async);
     *  - the body is strict `{text}` — legacy `parts`/`agent`/`model`/
     *    `effort` keys are rejected with HTTP 400;
     *  - agent/model/effort selection happen through their own endpoints
     *    (see [agentBody] / [modelBody]).
     */
    fun promptBody(text: String): String = buildString {
        append("{\"text\":").append(jsonString(text)).append('}')
    }

    /** `POST /session/:id/agent` — `{"agent":"build"|"plan"}` (Agent.ID). */
    fun agentBody(mode: AgentMode): String =
        "{\"agent\":" + jsonString(mode.name.lowercase()) + "}"

    /**
     * `POST /session/:id/model` — `Model.Ref` is strictly
     * `{providerID, id, variant?}` (`additionalProperties:false`).
     * Reasoning effort maps to the optional `variant` (effort levels are
     * model variants upstream); omitted when null/OFF.
     */
    fun modelBody(model: ModelRef, effort: ReasoningEffort?): String = buildString {
        append("{\"model\":{\"providerID\":").append(jsonString(model.provider))
        append(",\"id\":").append(jsonString(model.id))
        if (effort != null && effort != ReasoningEffort.OFF) {
            append(",\"variant\":").append(jsonString(effort.id))
        }
        append("}}")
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
                sourceEngine = EngineId.OPENCODE,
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
