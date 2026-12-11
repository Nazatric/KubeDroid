package ai.kubedroid.core.agentbridge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Maps Claude Code `--output-format stream-json` lines to [AgentEvent]s
 * (RESEARCH §5b). Pure and stateful per session: tool input deltas accumulate
 * until `content_block_stop`, and the final `result` line closes the turn.
 */
class ClaudeStreamParser(
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {
    private val toolInputs = mutableMapOf<String, StringBuilder>()
    private val toolNames = mutableMapOf<String, String>()
    private var completed = false
    var sessionId: String? = null
        private set

    val sawCompletion: Boolean get() = completed

    fun parse(line: String): List<AgentEvent> {
        if (line.isBlank()) return emptyList()
        val root = try {
            json.parseToJsonElement(line).jsonObject
        } catch (_: Exception) {
            return listOf(
                AgentEvent.Failed(
                    code = "claude_ndjson",
                    detail = "unparseable stream line: ${line.take(200)}",
                    retryable = false,
                ),
            )
        }
        val events = mutableListOf<AgentEvent>()
        when (val type = root.string("type")) {
            "system" -> {
                root.string("session_id")?.let { sessionId = it }
                if (root.string("subtype") == "init") {
                    sessionId?.let { events += AgentEvent.Started(it) }
                }
            }
            "assistant" -> parseAssistant(root, events)
            "user" -> parseUserToolResults(root, events)
            "content_block_delta" -> parseDelta(root, events)
            "content_block_start" -> parseBlockStart(root, events)
            "result" -> parseResult(root, events)
            "error" -> {
                val error = root["error"] as? JsonObject
                events += AgentEvent.Failed(
                    code = error?.string("type") ?: "claude_error",
                    detail = error?.string("message") ?: line.take(400),
                    retryable = false,
                )
                completed = true
            }
            else -> Unit // stream control messages carry no chat semantics
        }
        return events
    }

    private fun parseAssistant(root: JsonObject, events: MutableList<AgentEvent>) {
        root.string("session_id")?.let { sessionId = it }
        val message = root["message"] as? JsonObject ?: return
        val content = message["content"] as? JsonArray ?: return
        for (block in content) {
            val obj = block as? JsonObject ?: continue
            when (obj.string("type")) {
                "thinking" -> events += AgentEvent.Thinking(
                    text = obj.string("thinking") ?: "",
                    elapsedMs = 0L,
                    tokens = null,
                )
                "text" -> obj.string("text")?.let { events += AgentEvent.TextDelta(it) }
                "tool_use" -> {
                    val id = obj.string("id") ?: continue
                    val name = obj.string("name") ?: "tool"
                    toolNames[id] = name
                    events += AgentEvent.ToolCall(
                        id = id,
                        name = name,
                        inputJson = obj["input"]?.toString() ?: "{}",
                        status = AgentEvent.ToolCall.Status.RUNNING,
                    )
                }
            }
        }
    }

    private fun parseUserToolResults(root: JsonObject, events: MutableList<AgentEvent>) {
        root.string("session_id")?.let { sessionId = it }
        val message = root["message"] as? JsonObject ?: return
        val content = message["content"] as? JsonArray ?: return
        for (block in content) {
            val obj = block as? JsonObject ?: continue
            if (obj.string("type") != "tool_result") continue
            val id = obj.string("tool_use_id") ?: continue
            val output = when (val inner = obj["content"]) {
                is JsonPrimitive -> inner.contentOrNull ?: ""
                is JsonArray -> inner.joinToString("\n") { element ->
                    (element as? JsonObject)?.string("text") ?: element.toString()
                }
                else -> ""
            }
            val isError = obj["is_error"]?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } == true
            events += AgentEvent.ToolResult(id = id, output = output.take(20_000), isError = isError)
            events += AgentEvent.ToolCall(
                id = id,
                name = toolNames[id] ?: "tool",
                inputJson = "{}",
                status = if (isError) AgentEvent.ToolCall.Status.ERROR else AgentEvent.ToolCall.Status.OK,
            )
        }
    }

    private fun parseBlockStart(root: JsonObject, events: MutableList<AgentEvent>) {
        val block = root["content_block"] as? JsonObject ?: return
        when (block.string("type")) {
            "tool_use" -> {
                val id = block.string("id") ?: return
                toolNames[id] = block.string("name") ?: "tool"
                toolInputs[id] = StringBuilder()
                events += AgentEvent.ToolCall(
                    id = id,
                    name = toolNames.getValue(id),
                    inputJson = "{}",
                    status = AgentEvent.ToolCall.Status.RUNNING,
                )
            }
            else -> Unit
        }
    }

    private fun parseDelta(root: JsonObject, events: MutableList<AgentEvent>) {
        val delta = root["delta"] as? JsonObject ?: return
        when (delta.string("type")) {
            "text_delta" -> delta.string("text")?.let {
                if (it.isNotEmpty()) events += AgentEvent.TextDelta(it)
            }
            "thinking_delta" -> delta.string("thinking")?.let {
                if (it.isNotEmpty()) events += AgentEvent.Thinking(it, 0L, null)
            }
            "input_json_delta" -> {
                val partial = delta.string("partial_json") ?: return
                // Accumulate streamed tool input; the authoritative object
                // also arrives on the `assistant` tool_use block, so this is
                // only used to keep partial state coherent.
                toolInputs.values.lastOrNull()?.append(partial)
            }
            else -> Unit
        }
    }

    private fun parseResult(root: JsonObject, events: MutableList<AgentEvent>) {
        root.string("session_id")?.let { sessionId = it }
        val usage = root["usage"] as? JsonObject
        if (usage != null) {
            events += AgentEvent.Usage(
                input = usage.int("input_tokens") + usage.int("cache_read_input_tokens") +
                    usage.int("cache_creation_input_tokens"),
                output = usage.int("output_tokens"),
                costUsd = (root["total_cost_usd"] as? JsonPrimitive)
                    ?.contentOrNull?.toDoubleOrNull(),
            )
        }
        when (val subtype = root.string("subtype")) {
            "success" -> {
                completed = true
                events += AgentEvent.Completed(stopReason = "success")
            }
            null -> {
                completed = true
                events += AgentEvent.Completed(stopReason = "done")
            }
            else -> {
                completed = true
                events += AgentEvent.Failed(
                    code = "claude_$subtype",
                    detail = root.string("result") ?: root.toString().take(400),
                    retryable = subtype == "error_max_turns",
                )
            }
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
}
