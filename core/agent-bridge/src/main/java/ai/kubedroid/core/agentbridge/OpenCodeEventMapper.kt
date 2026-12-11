package ai.kubedroid.core.agentbridge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Maps OpenCode SSE frames to [AgentEvent]s. The server has shipped both
 * full-snapshot (`message.part.updated`) and incremental (`*.delta`) shapes
 * across releases, so text/thinking parts are tracked per part id: deltas
 * append, a snapshot contributes only the not-yet-emitted suffix, and a
 * snapshot identical to what was streamed is a no-op — the feed renders each
 * character exactly once regardless of which shape arrives. Unknown event
 * types are ignored (forward compatible); recognized failures always surface
 * as [AgentEvent.Failed].
 *
 * One mapper instance covers one assistant turn (constructed per `send`).
 */
class OpenCodeEventMapper(
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {
    private val textEmitted = mutableMapOf<String, String>()
    private val thinkingEmitted = mutableMapOf<String, String>()
    private val toolState = mutableMapOf<String, AgentEvent.ToolCall.Status>()

    /** Returns events for [frame] when it belongs to [sessionId] (or carries no session). */
    fun map(frame: SseFrame, sessionId: String): List<AgentEvent> {
        val root = try {
            json.parseToJsonElement(frame.data).jsonObject
        } catch (_: Exception) {
            return emptyList()
        }
        val props = root["properties"] as? JsonObject ?: root
        val eventSession = props.string("sessionID")
            ?: (props["part"] as? JsonObject)?.string("sessionID")
            ?: (props["session"] as? JsonObject)?.string("id")
        if (eventSession != null && eventSession != sessionId) return emptyList()

        val type = root.string("type") ?: frame.event ?: return emptyList()
        val events = mutableListOf<AgentEvent>()
        when {
            type == "session.idle" || type == "session.completed" ->
                events += AgentEvent.Completed(stopReason = type.substringAfter('.'))

            type == "server.connected" -> Unit

            type.endsWith(".delta") -> {
                val part = props["part"] as? JsonObject
                val delta = props.string("delta")
                when {
                    part != null -> handlePart(part, partial = delta, full = null, events)
                    delta != null -> events += AgentEvent.TextDelta(delta)
                }
            }

            type.endsWith(".updated") -> {
                val part = props["part"] as? JsonObject ?: return events
                handlePart(
                    part,
                    partial = props.string("delta"),
                    full = part.string("text") ?: part.string("thinking"),
                    events = events,
                )
            }

            type.endsWith(".failed") || type.endsWith(".error") ->
                events += AgentEvent.Failed(
                    code = type,
                    detail = props.toString().take(500),
                    retryable = true,
                )
        }
        return events
    }

    private fun handlePart(
        part: JsonObject,
        partial: String?,
        full: String?,
        events: MutableList<AgentEvent>,
    ) {
        val id = part.string("id") ?: return
        when (part.string("type")) {
            "text" -> emitIncremental(textEmitted, id, partial, full) {
                events += AgentEvent.TextDelta(it)
            }
            "thinking" -> emitIncremental(thinkingEmitted, id, partial, full) {
                events += AgentEvent.Thinking(it, 0L, null)
            }
            "tool" -> {
                val name = part.string("tool") ?: "tool"
                val state = part["state"] as? JsonObject
                val status = when (state?.string("status")) {
                    "completed" -> AgentEvent.ToolCall.Status.OK
                    "error" -> AgentEvent.ToolCall.Status.ERROR
                    else -> AgentEvent.ToolCall.Status.RUNNING
                }
                val input = state?.get("input")?.toString() ?: "{}"
                if (toolState[id] != status || status == AgentEvent.ToolCall.Status.RUNNING) {
                    toolState[id] = status
                    events += AgentEvent.ToolCall(id = id, name = name, inputJson = input, status = status)
                }
                if (status != AgentEvent.ToolCall.Status.RUNNING) {
                    val raw = state?.get("output")
                    val output = (raw as? JsonPrimitive)?.contentOrNull ?: raw?.toString() ?: ""
                    events += AgentEvent.ToolResult(
                        id = id,
                        output = output.take(20_000),
                        isError = status == AgentEvent.ToolCall.Status.ERROR,
                    )
                }
            }
            else -> Unit
        }
    }

    private fun emitIncremental(
        tracker: MutableMap<String, String>,
        id: String,
        partial: String?,
        full: String?,
        emit: (String) -> Unit,
    ) {
        if (partial != null) {
            if (partial.isNotEmpty()) {
                emit(partial)
                tracker[id] = (tracker[id] ?: "") + partial
            }
            return
        }
        if (full == null) return
        val soFar = tracker[id] ?: ""
        when {
            full == soFar -> Unit // redundant snapshot
            soFar.isEmpty() -> if (full.isNotEmpty()) {
                emit(full)
                tracker[id] = full
            }
            full.startsWith(soFar) && full.length > soFar.length -> {
                emit(full.substring(soFar.length))
                tracker[id] = full
            }
            else -> Unit // divergence inside one turn: deltas already on screen
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull
}
