package dev.nazatric.kubedroid.agent.acp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig

sealed interface AcpInboundFrame {
    data class Response(val id: JsonElement, val result: JsonElement?, val error: AcpRpcError?) : AcpInboundFrame
    data class Notification(val method: String, val params: JsonObject?) : AcpInboundFrame
    data class Request(val id: JsonElement, val method: String, val params: JsonObject?) : AcpInboundFrame
    data class IgnoredNonJsonLine(val rawLine: String) : AcpInboundFrame
}

data class AcpRpcError(val code: Int, val message: String, val data: JsonElement? = null)

data class AcpSessionDescription(
    val sessionId: String,
    val availableModels: List<AcpModelInfo>,
    val availableModes: List<AcpModeInfo>,
    val currentModelId: String?,
    val currentModeId: String?,
)

/** JSON-RPC 2.0 line codec. Malformed/banner stdout lines are ignored, never fatal. */
class AcpJsonRpcCodec(
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
) {
    fun decodeLine(rawLine: String): AcpInboundFrame {
        val line = rawLine.trim()
        if (line.isEmpty()) return AcpInboundFrame.IgnoredNonJsonLine(rawLine)
        val root = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull()
            ?: return AcpInboundFrame.IgnoredNonJsonLine(rawLine)
        if (root.string("jsonrpc") != "2.0") return AcpInboundFrame.IgnoredNonJsonLine(rawLine)
        val method = root.string("method")
        val hasId = root["id"]?.let { it !is JsonNull } == true
        if (method != null) {
            val params = root["params"] as? JsonObject
            return if (hasId) {
                val id = root["id"] ?: return AcpInboundFrame.IgnoredNonJsonLine(rawLine)
                AcpInboundFrame.Request(id, method, params)
            } else AcpInboundFrame.Notification(method, params)
        }
        val id = root["id"] ?: return AcpInboundFrame.IgnoredNonJsonLine(rawLine)
        val error = (root["error"] as? JsonObject)?.let { value ->
            AcpRpcError(value.int("code") ?: -32_000, value.string("message") ?: "Agent request failed", value["data"])
        }
        return if (root.containsKey("result") || error != null) {
            AcpInboundFrame.Response(id, root["result"], error)
        } else AcpInboundFrame.IgnoredNonJsonLine(rawLine)
    }

    fun encodeInitialize(id: Long, clientName: String = "KubeDroid", clientVersion: String = "0.11.5-alpha"): String =
        encodeRequest(
            id,
            "initialize",
            buildJsonObject {
                put("protocolVersion", 1)
                put("clientInfo", buildJsonObject { put("name", clientName); put("version", clientVersion) })
                put("clientCapabilities", buildJsonObject {
                    put("fs", buildJsonObject { put("readTextFile", true); put("writeTextFile", true) })
                })
            },
        )

    fun encodeSessionNew(id: Long, cwd: String, mcpServers: List<McpServerConfig> = emptyList()): String = encodeRequest(
        id,
        "session/new",
        buildJsonObject {
            put("cwd", normalizeWorkspaceCwd(cwd))
            put("mcpServers", buildJsonArray {
                mcpServers.filter { it.enabled }.forEach { server ->
                    add(buildJsonObject {
                        put("name", server.name)
                        if (server.url != null) {
                            put("type", "http")
                            put("url", server.url)
                            put("headers", buildJsonArray {
                                server.headers.forEach { (name, value) ->
                                    add(buildJsonObject { put("name", name); put("value", value) })
                                }
                            })
                        } else {
                            val command = server.command.orEmpty()
                            require(command.isNotBlank()) { "MCP command is required" }
                            if (command.startsWith('/')) put("command", command) else put("command", "/usr/bin/env")
                            put("args", buildJsonArray {
                                if (!command.startsWith('/')) add(JsonPrimitive(command))
                                server.args.forEach { add(JsonPrimitive(it)) }
                            })
                            put("env", buildJsonArray {
                                server.env.forEach { (name, value) ->
                                    add(buildJsonObject { put("name", name); put("value", value) })
                                }
                            })
                        }
                    })
                }
            })
        },
    )

    fun redactedRequestShape(frame: String): String = redactedFrameSummary(frame)

    /** Redacted method plus a bounded payload shape for the in-app ACP trace. */
    fun redactedFrameSummary(frame: String, maxCharacters: Int = 320): String {
        val limit = maxCharacters.coerceAtLeast(0)
        val root = runCatching { json.parseToJsonElement(frame).jsonObject }.getOrNull()
            ?: return "<non-JSON frame>".take(limit)
        val method = root.string("method") ?: if (root.containsKey("error")) "response.error" else "response"
        val params = root["params"] ?: root["result"] ?: root["error"] ?: JsonObject(emptyMap())
        val summary = "$method ${encodeRaw(payloadShape(params))}"
        return summary.take(limit)
    }

    private fun payloadShape(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> buildJsonObject {
            element.entries.take(20).forEach { (key, value) ->
                val safeKey = if (key.contains(Regex("(?i)(password|token|secret|api.?key|authorization)"))) "[redacted-key]" else key.take(48)
                put(safeKey, payloadShape(value))
            }
        }
        is JsonArray -> JsonArray(element.take(4).map(::payloadShape))
        is JsonPrimitive -> when {
            element.isString -> JsonPrimitive(if (element.contentOrNull in setOf("agent_message_chunk", "agent_thought_chunk", "tool_call", "tool_call_update", "plan", "current_mode_update", "config_option_update", "available_commands_update")) element.content else "[text]")
            else -> element
        }
        else -> element
    }

    fun redactedJson(element: JsonElement): String = encodeRaw(redactElement(element))

    fun redactText(value: String): String = value
        .replace(
            Regex("""(?i)(["']?(?:authorization|auth|password|token|secret|api[_-]?key)["']?\s*[:=]\s*["']?)(?:bearer\s+)?[^,\s"'}]+"""),
            "${'$'}1[redacted]",
        )

    fun normalizeWorkspaceCwd(cwd: String): String {
        require(cwd.startsWith("/workspace") && (cwd == "/workspace" || cwd.startsWith("/workspace/"))) {
            "ACP working directory must be inside /workspace"
        }
        require(!cwd.endsWith('/') && !cwd.contains("//") && cwd.split('/').none { it == "." || it == ".." }) {
            "ACP working directory must be normalized"
        }
        return cwd
    }

    private fun redactElement(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> {
            val namedSensitiveValue = element.string("name")?.contains(Regex("(?i)(password|token|secret|api.?key|authorization)")) == true
            buildJsonObject {
                element.forEach { (childKey, child) ->
                    val sensitive = childKey.contains(Regex("(?i)(password|token|secret|api.?key|authorization)")) ||
                        (namedSensitiveValue && childKey == "value")
                    put(childKey, if (sensitive) JsonPrimitive("[redacted]") else redactElement(child))
                }
            }
        }
        is JsonArray -> JsonArray(element.map(::redactElement))
        is JsonPrimitive -> if (element.isString) JsonPrimitive(redactText(element.content)) else element
        else -> element
    }

    fun encodeSessionPrompt(id: Long, sessionId: String, text: String): String = encodeRequest(
        id,
        "session/prompt",
        buildJsonObject {
            put("sessionId", sessionId)
            put("prompt", buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", text) }) })
        },
    )

    fun encodeSessionCancel(sessionId: String): String = encodeNotification(
        "session/cancel",
        buildJsonObject { put("sessionId", sessionId) },
    )

    fun encodeSessionSetModel(id: Long, sessionId: String, modelId: String): String = encodeRequest(
        id,
        "session/set_model",
        buildJsonObject { put("sessionId", sessionId); put("modelId", modelId) },
    )

    fun encodePermissionResponse(id: JsonElement, optionId: String?): String = encodeResponse(
        id,
        if (optionId == null) {
            buildJsonObject { put("outcome", buildJsonObject { put("outcome", "cancelled") }) }
        } else {
            buildJsonObject { put("outcome", buildJsonObject { put("outcome", "selected"); put("optionId", optionId) }) }
        },
    )

    fun encodeFileReadResponse(id: JsonElement, content: String): String = encodeResponse(
        id,
        buildJsonObject { put("content", content) },
    )

    fun encodeFileWriteResponse(id: JsonElement): String = encodeResponse(id, buildJsonObject { })

    fun idKey(id: JsonElement): String = id.toString()

    fun encodeErrorResponse(id: JsonElement, code: Int = -32601, message: String = "Method not found"): String =
        encodeRaw(buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("error", buildJsonObject { put("code", code); put("message", message) })
        })

    fun encodeRequest(id: Long, method: String, params: JsonObject): String = encodeRaw(
        buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params)
        },
    )

    fun encodeNotification(method: String, params: JsonObject): String = encodeRaw(
        buildJsonObject { put("jsonrpc", "2.0"); put("method", method); put("params", params) },
    )

    fun encodeResponse(id: JsonElement, result: JsonElement): String = encodeRaw(
        buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", result) },
    )

    fun parseSessionDescription(result: JsonElement?, fallbackSessionId: String? = null): AcpSessionDescription? {
        val data = result as? JsonObject ?: return null
        val sessionId = data.string("sessionId") ?: fallbackSessionId ?: return null
        val modelsObject = data["models"] as? JsonObject
        val models = (modelsObject?.get("availableModels") as? JsonArray ?: data["availableModels"] as? JsonArray)
            .orEmpty().mapNotNull { entry ->
                val item = entry as? JsonObject ?: return@mapNotNull null
                item.string("modelId")?.let { AcpModelInfo(it, item.string("name")) }
                    ?: item.string("id")?.let { AcpModelInfo(it, item.string("name")) }
            }
        val modesObject = data["modes"] as? JsonObject
        val modes = (modesObject?.get("availableModes") as? JsonArray ?: data["availableModes"] as? JsonArray)
            .orEmpty().mapNotNull { entry ->
                val item = entry as? JsonObject ?: return@mapNotNull null
                item.string("id")?.let { AcpModeInfo(it, item.string("name")) }
            }
        return AcpSessionDescription(
            sessionId,
            models,
            modes,
            modelsObject?.string("currentModelId") ?: data.string("currentModelId"),
            modesObject?.string("currentModeId") ?: data.string("currentModeId"),
        )
    }

    fun parsePromptResultText(result: JsonElement?): String? = (result as? JsonObject)?.chunkText()

    fun parsePromptStopReason(result: JsonElement?): String =
        (result as? JsonObject)?.string("stopReason") ?: "completed"

    fun parseSessionUpdate(params: JsonObject?, fallbackSessionId: String? = null): List<AcpEvent> {
        params ?: return emptyList()
        val sessionId = params.string("sessionId") ?: fallbackSessionId ?: ""
        val nested = params["update"] as? JsonObject
        val topLevel = params["sessionUpdate"] as? JsonObject
        val updatePayload = nested ?: topLevel ?: params
        val updateValue = nested?.get("sessionUpdate") ?: topLevel?.get("sessionUpdate") ?: params["sessionUpdate"] ?: params["type"]
        val update = (updateValue as? JsonPrimitive)?.contentOrNull
            ?: updatePayload.string("type")
            ?: return emptyList()
        return when (update) {
            "agent_message_chunk" -> updatePayload.chunkText()?.let { listOf(AcpEvent.TextChunk(sessionId, it)) }.orEmpty()
            "agent_thought_chunk" -> updatePayload.chunkText()?.let { listOf(AcpEvent.ThoughtChunk(sessionId, it)) }.orEmpty()
            "tool_call", "tool_call_update" -> parseToolCall(updatePayload)?.let { listOf(AcpEvent.ToolCallUpdated(sessionId, it)) }.orEmpty()
            "plan" -> listOf(AcpEvent.PlanUpdated(sessionId, updatePayload.array("entries").mapNotNull { item ->
                val entry = item as? JsonObject ?: return@mapNotNull null
                AcpPlanEntry(entry.string("content") ?: entry.string("title") ?: "", entry.string("status"))
            }))
            "available_commands_update" -> listOf(AcpEvent.CommandsUpdated(sessionId, updatePayload.array("availableCommands").mapNotNull { item ->
                val command = item as? JsonObject ?: return@mapNotNull null
                command.string("name")?.let { AcpSlashCommand(it, command.string("description")) }
            }))
            "current_mode_update" -> listOf(AcpEvent.CurrentModeUpdated(sessionId, updatePayload.string("currentModeId") ?: updatePayload.string("modeId")))
            "config_option_update" -> {
                val entries = (updatePayload["configOptions"] as? JsonArray)
                    ?: (updatePayload["configOption"] as? JsonArray)
                    ?: JsonArray(listOfNotNull(updatePayload["configOption"] as? JsonObject))
                listOf(AcpEvent.ConfigOptionsUpdated(sessionId, entries.mapNotNull { item ->
                    val option = item as? JsonObject ?: return@mapNotNull null
                    val id = option.string("id") ?: option.string("configId") ?: return@mapNotNull null
                    val sensitive = id.contains(Regex("(?i)(password|token|secret|key|authorization)")) ||
                        option.string("name")?.contains(Regex("(?i)(password|token|secret|key|authorization)")) == true
                    AcpConfigOption(id, option.string("name"), if (sensitive) JsonPrimitive("[redacted]") else option["currentValue"])
                }))
            }
            else -> emptyList()
        }
    }

    fun parsePermissionRequest(frame: AcpInboundFrame.Request): AcpEvent.PermissionRequested? {
        if (frame.method != "session/request_permission") return null
        val params = frame.params ?: return null
        val options = params.array("options").mapNotNull { item ->
            val option = item as? JsonObject ?: return@mapNotNull null
            option.string("optionId")?.let { AcpPermissionOption(it, option.string("name") ?: it, option.string("kind")) }
        }
        val tool = params["toolCall"] as? JsonObject
        return AcpEvent.PermissionRequested(
            requestId = frame.id.asRpcIdString(),
            sessionId = params.string("sessionId") ?: "",
            title = tool?.string("title") ?: params.string("title") ?: "Allow action?",
            detail = tool?.string("rawInput") ?: params.string("detail"),
            options = options,
        )
    }

    fun parseNotificationEvents(frame: AcpInboundFrame.Notification, fallbackSessionId: String? = null): List<AcpEvent> = when (frame.method) {
        "session/update" -> parseSessionUpdate(frame.params, fallbackSessionId)
        "session/complete" -> listOf(AcpEvent.TurnCompleted(
            frame.params?.string("sessionId") ?: fallbackSessionId.orEmpty(),
            frame.params?.string("stopReason") ?: "completed",
        ))
        else -> emptyList()
    }

    private fun parseToolCall(payload: JsonObject): AcpToolCallInfo? {
        val tool = (payload["toolCall"] as? JsonObject) ?: payload
        val id = tool.string("toolCallId") ?: tool.string("id") ?: return null
        val rawStatus = tool.string("status") ?: "pending"
        val status = when (rawStatus.lowercase()) {
            "in_progress", "running" -> AcpToolStatus.IN_PROGRESS
            "completed", "done" -> AcpToolStatus.COMPLETED
            "failed", "error" -> AcpToolStatus.FAILED
            else -> AcpToolStatus.PENDING
        }
        return AcpToolCallInfo(
            id = id,
            title = tool.string("title") ?: tool.string("name") ?: "Working",
            kind = tool.string("kind"),
            status = status,
            summary = tool.string("content") ?: tool.string("summary"),
        )
    }

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull
    private fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
    private fun JsonObject.chunkText(): String? {
        val content = this["content"]
        val fromContent = when (content) {
            is JsonPrimitive -> content.contentOrNull
            is JsonObject -> content.string("text") ?: content.string("delta") ?: content.string("content")
            is JsonArray -> content.mapNotNull { item ->
                val block = item as? JsonObject ?: return@mapNotNull (item as? JsonPrimitive)?.contentOrNull
                block.string("text") ?: block.string("delta")
            }.joinToString("")
            else -> null
        }
        return fromContent?.takeIf(String::isNotEmpty) ?: string("text") ?: string("delta")
    }

    private fun JsonElement.asRpcIdString(): String = when (this) {
        is JsonPrimitive -> contentOrNull ?: toString()
        else -> toString()
    }

    private fun encodeRaw(value: JsonElement): String = json.encodeToString(JsonElement.serializer(), value)
}
