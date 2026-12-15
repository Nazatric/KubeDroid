package ai.kubedroid.feature.settings.inspector

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Which agent config an entry lives in. */
enum class McpSource { OPENCODE, CLAUDE }

/** How to reach an MCP server: HTTP(S) endpoint or in-sandbox stdio command. */
sealed interface McpTransport {
    data class Http(val url: String, val authHeader: String?) : McpTransport
    data class Stdio(
        val command: String,
        val args: List<String>,
        val env: Map<String, String>,
    ) : McpTransport

    data class Unsupported(val reason: String) : McpTransport
}

data class McpServerEntry(
    val source: McpSource,
    val name: String,
    val transport: McpTransport,
    val raw: JsonObject,
)

/**
 * Pure parser for the `.mcp` / `.mcpServers` subtrees of the two agent
 * configs. Input is the object text produced by
 * `jq -c '(((.mcp // {}) | del(.servers)) + (.mcp.servers // {}))'`
 * (or `.mcpServers` for Claude); parsing
 * never touches disk so it is unit-testable.
 */
object McpConfigScan {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(source: McpSource, objectText: String): List<McpServerEntry> {
        val root = runCatching { json.parseToJsonElement(objectText) }.getOrNull() as? JsonObject
            ?: return emptyList()
        return root.mapNotNull { (name, def) ->
            val obj = def as? JsonObject ?: return@mapNotNull null
            McpServerEntry(
                source = source,
                name = name,
                transport = transportOf(obj),
                raw = obj,
            )
        }.sortedBy { it.name.lowercase() }
    }

    private fun transportOf(obj: JsonObject): McpTransport {
        val url = (obj["url"] as? JsonPrimitive)?.contentOrNull
        val command = (obj["command"] as? JsonPrimitive)?.contentOrNull
        if (command != null) {
            val args = buildList {
                when (val a = obj["args"]) {
                    is JsonArray -> a.forEach { el ->
                        (el as? JsonPrimitive)?.contentOrNull?.let { add(it) }
                    }
                    else -> Unit
                }
            }
            val env = buildMap {
                val e = obj["env"] as? JsonObject ?: return@buildMap
                e.forEach { (k, v) ->
                    (v as? JsonPrimitive)?.contentOrNull?.let { put(k, it) }
                }
            }
            return McpTransport.Stdio(command, args, env)
        }
        if (url != null) {
            if (url.isBlank()) {
                // Device: `"url": ""` used to parse as a probeable Http
                // and curl answered (3) URL rejected.
                val t = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: "?"
                return McpTransport.Unsupported("blank url (type=$t)")
            }
            val headers = obj["headers"] as? JsonObject
            val auth = headers?.entries?.firstNotNullOfOrNull { (k, v) ->
                if (k.equals("authorization", ignoreCase = true)) {
                    (v as? JsonPrimitive)?.contentOrNull?.let { value ->
                        if (value.startsWith("Authorization:", ignoreCase = true)) {
                            value
                        } else {
                            "Authorization: $value"
                        }
                    }
                } else {
                    null
                }
            }
            return McpTransport.Http(url, auth)
        }
        val type = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: "?"
        return McpTransport.Unsupported("missing url/command (type=$type)")
    }
}
