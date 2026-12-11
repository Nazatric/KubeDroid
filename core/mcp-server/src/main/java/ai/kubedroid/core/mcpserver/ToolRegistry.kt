package ai.kubedroid.core.mcpserver

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * One MCP tool: SDK-free description so Milestone 5 can register every
 * `apk_*` tool by appending specs — the server, auth gate and registry
 * stay untouched. The host maps [ToolOutcome] onto the SDK's
 * `CallToolResult` blocks at registration time.
 */
data class McpToolSpec(
    val name: String,
    val description: String,
    val schema: JsonObject,
    val handler: suspend (JsonObject?) -> ToolOutcome,
)

/** What a tool returns, mapped to MCP content blocks by the host. */
sealed interface ToolOutcome {
    data class Text(val text: String, val isError: Boolean = false) : ToolOutcome

    /** Base64 PNG already downscaled by the tool. */
    data class Image(val base64Png: String) : ToolOutcome

    /** Ordered mix (diagnostic text + image). */
    data class Multi(val parts: List<ToolOutcome>) : ToolOutcome
}

/**
 * Ordered tool registry. [register] is additive; the host re-reads
 * [snapshot] whenever it (re)builds the SDK server.
 */
class ToolRegistry {
    private val tools = LinkedHashMap<String, McpToolSpec>()

    fun register(spec: McpToolSpec): ToolRegistry {
        require(spec.name.isNotBlank()) { "tool name must not be blank" }
        require(!tools.containsKey(spec.name)) { "duplicate tool name: ${spec.name}" }
        tools[spec.name] = spec
        return this
    }

    fun registerAll(specs: Iterable<McpToolSpec>): ToolRegistry {
        for (spec in specs) register(spec)
        return this
    }

    fun snapshot(): List<McpToolSpec> = tools.values.toList()

    fun names(): List<String> = tools.keys.toList()

    fun size(): Int = tools.size
}

/** Tiny schema helper: `{"type":"object","properties":{...},"required":[...]}`. */
fun toolSchema(
    properties: JsonObject,
    required: List<String> = emptyList(),
): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", properties)
    if (required.isNotEmpty()) {
        put(
            "required",
            kotlinx.serialization.json.JsonArray(
                required.map { kotlinx.serialization.json.JsonPrimitive(it) },
            ),
        )
    }
}
