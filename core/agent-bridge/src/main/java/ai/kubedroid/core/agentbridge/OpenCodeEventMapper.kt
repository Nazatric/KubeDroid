package ai.kubedroid.core.agentbridge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Maps OpenCode SSE frames to [AgentEvent]s.
 *
 * Two wire shapes are supported:
 *  - **v2.5.1 V2Event envelope** (device `81ed0d0`: `"hi"` produced an
 *    EMPTY reply because every delta was silently dropped) —
 *    `{"id","created","type","location","data":{...}}` with event types
 *    `session.text.delta`, `session.reasoning.delta`,
 *    `session.tool.called/success/failed`,
 *    `session.message.content.updated`, `session.execution.failed`,
 *    `session.step.failed`, `session.idle`. The payload lives under `data`.
 *  - legacy `{type, properties}` shapes (`message.part.*`) kept for
 *    compatibility.
 *
 * Text/thinking stream as deltas keyed by `assistantMessageID`;
 * `.ended` snapshots contribute only the not-yet-emitted suffix.
 * Tool lifecycle: `tool.called` → RUNNING, `tool.success/failed` →
 * terminal ToolCall + ToolResult (a failed TOOL never kills the turn —
 * only `session.execution.failed` / `session.step.failed` do, and those
 * surface as a visible [AgentEvent.Failed] exactly once; the trailing
 * `session.idle` is then suppressed so a failed turn never renders as a
 * silent success). Unknown event types are ignored (forward compatible).
 *
 * One mapper instance covers one assistant turn (constructed per `send`).
 */
class OpenCodeEventMapper(
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {
    private val textEmitted = mutableMapOf<String, String>()
    private val thinkingEmitted = mutableMapOf<String, String>()
    private val toolState = mutableMapOf<String, AgentEvent.ToolCall.Status>()
    private val toolNames = mutableMapOf<String, String>()
    private val toolInputs = mutableMapOf<String, String>()
    private val toolResultEmitted = mutableSetOf<String>()

    /** Set once a turn-fatal failure has been emitted (idle suppressed). */
    var turnFailed: Boolean = false
        private set

    /** Returns events for [frame] when it belongs to [sessionId] (or carries no session). */
    fun map(frame: SseFrame, sessionId: String): List<AgentEvent> {
        val root = try {
            json.parseToJsonElement(frame.data).jsonObject
        } catch (_: Exception) {
            return emptyList()
        }
        // v2.5.1 keeps the payload in `data`; legacy used `properties`.
        val props = (root["data"] as? JsonObject)
            ?: (root["properties"] as? JsonObject)
            ?: root
        val eventSession = props.string("sessionID")
            ?: (props["part"] as? JsonObject)?.string("sessionID")
            ?: (props["session"] as? JsonObject)?.string("id")
        if (eventSession != null && eventSession != sessionId) return emptyList()

        val type = root.string("type") ?: frame.event ?: return emptyList()
        val events = mutableListOf<AgentEvent>()
        when {
            type == "server.connected" -> Unit

            // ---------- OpenCode v2.5.1 (openapi.json@v2.5.1) ----------
            type == "session.text.delta" -> props.string("delta")?.let { delta ->
                if (delta.isNotEmpty()) {
                    events += AgentEvent.TextDelta(delta)
                    // Track the streamed prefix so the .ended snapshot
                    // contributes only the missing suffix (never a
                    // duplicated full reply).
                    val key = props.string("assistantMessageID") ?: "text"
                    textEmitted[key] = (textEmitted[key] ?: "") + delta
                }
            }

            type == "session.text.ended" -> props.string("text")?.let { full ->
                val key = props.string("assistantMessageID") ?: "text"
                emitIncremental(textEmitted, key, partial = null, full = full) {
                    events += AgentEvent.TextDelta(it)
                }
            }

            type == "session.reasoning.delta" -> props.string("delta")?.let { delta ->
                if (delta.isNotEmpty()) {
                    events += AgentEvent.Thinking(delta, 0L, null)
                    val key = props.string("assistantMessageID") ?: "reasoning"
                    thinkingEmitted[key] = (thinkingEmitted[key] ?: "") + delta
                }
            }

            type == "session.reasoning.ended" -> props.string("text")?.let { full ->
                val key = props.string("assistantMessageID") ?: "reasoning"
                emitIncremental(thinkingEmitted, key, partial = null, full = full) {
                    events += AgentEvent.Thinking(it, 0L, null)
                }
            }

            // Streamed fragments — `tool.called` / `.ended` snapshots carry
            // the complete payloads; emitting fragments would corrupt the feed.
            type == "session.tool.input.delta" || type == "session.compaction.delta" -> Unit

            type == "session.tool.called" -> {
                val id = props.string("id") ?: return events
                (props["input"] as? JsonObject)?.let { input ->
                    toolInputs[id] = input.toString()
                }
                emitToolCall(
                    id = id,
                    name = toolNames[id] ?: "tool",
                    status = AgentEvent.ToolCall.Status.RUNNING,
                    events = events,
                )
            }

            type == "session.tool.success" -> {
                val id = props.string("id") ?: return events
                emitToolCall(
                    id = id,
                    name = toolNames[id] ?: "tool",
                    status = AgentEvent.ToolCall.Status.OK,
                    events = events,
                )
                emitToolResult(id, contentText(props["content"]), isError = false, events = events)
            }

            type == "session.tool.failed" -> {
                // A failed TOOL is part of the turn, not the end of it.
                val id = props.string("id") ?: return events
                emitToolCall(
                    id = id,
                    name = toolNames[id] ?: "tool",
                    status = AgentEvent.ToolCall.Status.ERROR,
                    events = events,
                )
                val detail = contentText(props["error"]).ifEmpty { contentText(props["content"]) }
                emitToolResult(id, detail, isError = true, events = events)
            }

            type == "session.message.content.updated" -> {
                // Snapshot of the assistant message: the ONLY place the
                // tool NAME ships (`Assistant.Tool.name`) — reconcile it.
                val content = props["content"] as? JsonArray ?: return events
                for (element in content) {
                    val part = element as? JsonObject ?: continue
                    if (part.string("type") != "tool") continue
                    val id = part.string("id") ?: continue
                    val name = part.string("name") ?: continue
                    val state = part["state"] as? JsonObject
                    val status = when (state?.string("status")) {
                        "completed" -> AgentEvent.ToolCall.Status.OK
                        "error" -> AgentEvent.ToolCall.Status.ERROR
                        else -> AgentEvent.ToolCall.Status.RUNNING
                    }
                    (state?.get("input") as? JsonObject)?.let { toolInputs[id] = it.toString() }
                    emitToolCall(id = id, name = name, status = status, events = events)
                    when (status) {
                        AgentEvent.ToolCall.Status.OK -> emitToolResult(
                            id,
                            contentText(state),
                            isError = false,
                            events = events,
                        )
                        AgentEvent.ToolCall.Status.ERROR -> emitToolResult(
                            id,
                            contentText(state?.get("error")).ifEmpty { contentText(state) },
                            isError = true,
                            events = events,
                        )
                        else -> Unit
                    }
                }
            }

            // Turn-fatal (device mandate: ANY server error must be visible).
            type == "session.execution.failed" || type == "session.step.failed" -> {
                if (!turnFailed) {
                    turnFailed = true
                    val detail = contentText(props["error"]).ifEmpty { props.toString().take(500) }
                    events += AgentEvent.Failed(
                        code = type,
                        detail = detail,
                        retryable = true,
                    )
                }
            }

            type == "session.execution.interrupted" -> {
                if (!turnFailed) events += AgentEvent.Completed(stopReason = "interrupted")
            }

            type == "session.idle" || type == "session.completed" -> {
                // A failed turn must not later render as a silent success.
                if (!turnFailed) {
                    events += AgentEvent.Completed(stopReason = type.substringAfter('.'))
                }
            }

            // ---------- legacy shapes (pre-v2.5.1) ----------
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

    private fun emitToolCall(
        id: String,
        name: String,
        status: AgentEvent.ToolCall.Status,
        events: MutableList<AgentEvent>,
    ) {
        val nameChanged = toolNames[id] != name
        if (toolState[id] != status || nameChanged) {
            toolNames[id] = name
            toolState[id] = status
            events += AgentEvent.ToolCall(
                id = id,
                name = name,
                inputJson = toolInputs.getOrPut(id) { "{}" },
                status = status,
            )
        }
    }

    private fun emitToolResult(
        id: String,
        output: String,
        isError: Boolean,
        events: MutableList<AgentEvent>,
    ) {
        if (!toolResultEmitted.add(id)) return
        events += AgentEvent.ToolResult(
            id = id,
            output = output.take(20_000),
            isError = isError,
        )
    }

    /** Text extracted from Tool.Content arrays / error objects / strings. */
    private fun contentText(element: JsonElement?): String = when (element) {
        null -> ""
        is JsonPrimitive -> element.contentOrNull ?: ""
        is JsonArray -> element.joinToString("\n") { contentText(it) }
        is JsonObject -> element.string("text")
            ?: element.string("output")
            ?: element.string("message")
            ?: element.toString().take(20_000)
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
                val name = part.string("tool") ?: part.string("name") ?: "tool"
                val state = part["state"] as? JsonObject
                val status = when (state?.string("status")) {
                    "completed" -> AgentEvent.ToolCall.Status.OK
                    "error" -> AgentEvent.ToolCall.Status.ERROR
                    else -> AgentEvent.ToolCall.Status.RUNNING
                }
                val input = state?.get("input")?.toString() ?: "{}"
                toolNames[id] = name
                if (toolState[id] != status || status == AgentEvent.ToolCall.Status.RUNNING) {
                    toolState[id] = status
                    events += AgentEvent.ToolCall(id = id, name = name, inputJson = input, status = status)
                }
                if (status != AgentEvent.ToolCall.Status.RUNNING) {
                    val raw = state?.get("output")
                    val output = (raw as? JsonPrimitive)?.contentOrNull ?: raw?.toString() ?: ""
                    emitToolResult(id, output, isError = status == AgentEvent.ToolCall.Status.ERROR, events = events)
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
