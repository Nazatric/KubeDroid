package dev.nazatric.kubedroid.agent.mcp

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** MCP tool exposed by the embedded, explicitly registered tool set. */
@Serializable
data class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject = buildJsonObject { put("type", "object") },
)

fun interface McpToolInvoker {
    suspend fun invoke(name: String, arguments: JsonObject): JsonElement
}

/** Small JSON-RPC MCP surface. Unknown methods and tools return protocol errors, never crash callers. */
class McpProtocolHandler(
    tools: List<McpTool>,
    private val invoker: McpToolInvoker,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val toolAllowList: List<String> = emptyList(),
    private val toolAllowListProvider: (() -> List<String>)? = null,
    private val diagnostic: (String, String) -> Unit = { _, _ -> },
) {
    private val tools = tools.associateBy { it.name }

    suspend fun handle(line: String): String {
        val request = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull()
            ?: return error(JsonNull, -32700, "Parse error")
        val id = request["id"] ?: JsonNull
        val method = request["method"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
            ?: return error(id, -32600, "Invalid request")
        val params = request["params"] as? JsonObject ?: JsonObject(emptyMap())
        diagnostic("request", "method=${method.take(100)}")
        return runCatching {
            when (method) {
                "initialize" -> response(id, buildJsonObject {
                    put("protocolVersion", "2024-11-05")
                    put("capabilities", buildJsonObject { put("tools", buildJsonObject { }) })
                    put("serverInfo", buildJsonObject { put("name", "KubeDroid"); put("version", "0.11.7-alpha") })
                })
                "notifications/initialized" -> ""
                "ping" -> response(id, buildJsonObject { })
                "tools/list" -> response(id, buildJsonObject {
                    put("tools", json.parseToJsonElement(json.encodeToString(ListSerializer, tools.values.filter { isAllowed(it.name) })))
                })
                "tools/call" -> {
                    val name = params["name"]?.jsonPrimitive?.content
                        ?: return error(id, -32602, "Tool name is required")
                    if (name !in tools || !isAllowed(name)) return error(id, -32602, "Unknown tool")
                    val args = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                    diagnostic("tool_call", "name=${name.take(100)}")
                    val result = invoker.invoke(name, args)
                    diagnostic("tool_result", "name=${name.take(100)} success=true")
                    response(id, buildJsonObject {
                        put("content", buildJsonArray {
                            add(buildJsonObject { put("type", "text"); put("text", result.toString()) })
                        })
                        put("structuredContent", result)
                        put("isError", false)
                    })
                }
                else -> error(id, -32601, "Method not found")
            }
        }.getOrElse { failure ->
            diagnostic("tool_result", "success=false type=${failure.javaClass.simpleName.take(64)}")
            error(id, -32603, "Tool execution failed")
        }
    }

    private fun isAllowed(name: String): Boolean = if (toolAllowListProvider != null) {
        toolAllowListProvider.invoke().any { McpToolFilter.matches(name, listOf(it)) }
    } else McpToolFilter.matches(name, toolAllowList)

    private fun response(id: JsonElement, result: JsonElement): String = json.encodeToString(
        JsonObject.serializer(), buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", result) },
    )

    private fun error(id: JsonElement, code: Int, message: String): String = json.encodeToString(
        JsonObject.serializer(), buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id)
            put("error", buildJsonObject { put("code", code); put("message", message) })
        },
    )

    private companion object {
        val ListSerializer = kotlinx.serialization.builtins.ListSerializer(McpTool.serializer())
    }
}

/** Simple '*' and '?' glob matching; patterns are anchored and case-sensitive. */
object McpToolFilter {
    fun matches(name: String, patterns: List<String>): Boolean = patterns.isEmpty() || patterns.any { glob(it, name) }

    private fun glob(pattern: String, value: String): Boolean {
        var p = 0
        var v = 0
        var star = -1
        var retry = -1
        while (v < value.length) {
            when {
                p < pattern.length && (pattern[p] == '?' || pattern[p] == value[v]) -> { p++; v++ }
                p < pattern.length && pattern[p] == '*' -> { star = p++; retry = v }
                star >= 0 -> { p = star + 1; v = ++retry }
                else -> return false
            }
        }
        while (p < pattern.length && pattern[p] == '*') p++
        return p == pattern.length
    }
}

/** Persistable ACP MCP endpoint description. stdio entries are bridged by the runtime process. */
@Serializable
data class McpServerConfig(
    val name: String,
    val command: String? = null,
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val enabled: Boolean = true,
    val toolAllowList: List<String> = emptyList(),
)

object McpServerConfigCodec {
    private val json = Json { encodeDefaults = true }
    fun encode(configs: List<McpServerConfig>): String = json.encodeToString(
        kotlinx.serialization.builtins.ListSerializer(McpServerConfig.serializer()), configs,
    )
    fun decode(value: String): List<McpServerConfig> = runCatching {
        json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(McpServerConfig.serializer()), value)
    }.getOrDefault(emptyList())
}
