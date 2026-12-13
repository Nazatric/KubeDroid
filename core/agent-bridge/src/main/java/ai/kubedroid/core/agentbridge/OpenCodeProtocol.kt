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

    /**
     * P1.6 device root cause (POCO X7 Pro, `opencode serve v2.5.1`):
     * `/global/health` DOES NOT EXIST — the SPA catch-all answers it
     * `200 text/html` unprefixed and the API router `404` under `/api`
     * (device: `health: 200 text/html; 404`). openapi.json@v2.5.1 has
     * 171 paths, every one `/api/...`, and NO health route anywhere.
     * Liveness therefore probes documented GET routes that verifiably
     * answer `200 application/json`: `GET /info` ("Get server info")
     * first, `GET /provider` (provider registry) second. The trimmed
     * path-table fixture + `OpenCodeHealthPathContractTest` pin this
     * list against the real openapi so a CLI bump dropping either
     * route fails CI instead of the device.
     */
    val healthProbePaths: List<String> = listOf("/info", "/provider")

    fun basicAuth(password: String): String {
        val token = java.util.Base64.getEncoder()
            .encodeToString("$USERNAME:$password".toByteArray(Charsets.UTF_8))
        return "Basic $token"
    }

    fun authHeaders(password: String): Map<String, String> =
        mapOf("Authorization" to basicAuth(password), "Content-Type" to "application/json")

    /**
     * P2 device (video_1.mp4 00:54): OpenCode v2.5.1 wraps REST JSON
     * responses inside `{"data": ...}` — not just SSE events. Reading
     * top-level `id` threw `POST /session response has no id` and broke
     * session creation, model discovery and every model tap.
     *
     * Unwraps `{"data": X}` → `X` (looping while the wrapper repeats)
     * and passes anything else through untouched, so older/unwrapped
     * builds keep working.
     */
    fun unwrapData(element: JsonElement): JsonElement {
        var current = element
        while (current is JsonObject && current.containsKey("data")) {
            val inner = current["data"] ?: break
            if (inner === current) break
            current = inner
        }
        return current
    }

    /**
     * P1.5-b1 (device `POST /session HTTP 405`): OpenCode v2.5.1 serves
     * its Web-UI SPA on `/` and answers **`200 OK text/html`** to ANY
     * unknown unprefixed GET route — a bare `status in 200..299` check
     * cached `prefix = ""`, so `POST /session` hit the GET-only SPA
     * router → `HTTP 405 Method Not Allowed`.
     *
     * Rules (both required, `/api` probed FIRST so an HTML fallback can
     * never win):
     *  - a candidate is valid only when `status in 200..299` AND the
     *    response is JSON: an explicit non-JSON `Content-Type` (e.g.
     *    `text/html`) rejects immediately; otherwise the body must be a
     *    JSON object/array;
     *  - `/api` wins ties; unprefixed JSON is the fallback for builds
     *    that really serve without the prefix;
     *  - anything else returns null → the boot probe retries and then
     *    fails honestly instead of caching a prefix that 405s later.
     */
    fun isJsonResponse(result: HttpResult): Boolean {
        if (result.status == 204) return true // no content — never the HTML SPA
        val type = result.contentType.lowercase()
        if (type.isNotEmpty() && "json" !in type) return false
        val body = result.body.trimStart()
        return body.startsWith("{") || body.startsWith("[")
    }

    fun pickPrefix(unprefixed: HttpResult?, prefixed: HttpResult?): String? {
        val prefixedOk = prefixed != null &&
            prefixed.status in 200..299 &&
            isJsonResponse(prefixed)
        if (prefixedOk) return "/api"
        val unprefixedOk = unprefixed != null &&
            unprefixed.status in 200..299 &&
            isJsonResponse(unprefixed)
        return if (unprefixedOk) "" else null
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
    fun promptBody(text: String, files: List<String> = emptyList()): String = buildString {
        append("{\"text\":").append(jsonString(text))
        if (files.isNotEmpty()) {
            // openapi@v2.5.1 `POST /session/:id/prompt` -> files[] of
            // `PromptInput.FileAttachment {uri, name?}` (required: uri).
            // A staged local path becomes a server-side file: URL so the
            // model receives a REAL image part, not a text placeholder.
            append(",\"files\":[")
            files.forEachIndexed { index, path ->
                if (index > 0) append(',')
                val name = path.substringAfterLast('/')
                append("{\"uri\":").append(jsonString("file://$path"))
                append(",\"name\":").append(jsonString(name)).append('}')
            }
            append(']')
        }
        append('}')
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
                engine = EngineId.OPENCODE,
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
