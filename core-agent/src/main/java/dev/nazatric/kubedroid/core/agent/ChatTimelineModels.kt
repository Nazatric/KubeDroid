package dev.nazatric.kubedroid.core.agent

import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.acp.AcpToolStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ChatRole {
    @SerialName("user") USER,
    @SerialName("assistant") ASSISTANT,
}

@Serializable
enum class AcpToolCallStatus { PENDING, IN_PROGRESS, COMPLETED, FAILED }

@Serializable
data class TimelineToolCall(
    val id: String,
    val title: String,
    val kind: String = "other",
    val status: AcpToolCallStatus = AcpToolCallStatus.PENDING,
    val summary: String? = null,
    val diffText: String? = null,
)

@Serializable
data class TimelinePlanStep(val title: String, val status: String = "pending")

/** One assistant turn, updated incrementally from the existing ACP event stream. */
@Serializable
data class AssistantTurn(
    val id: String,
    val role: ChatRole = ChatRole.ASSISTANT,
    val agentName: String? = null,
    val modelName: String? = null,
    val thoughtText: String = "",
    val toolCalls: List<TimelineToolCall> = emptyList(),
    val planSteps: List<TimelinePlanStep> = emptyList(),
    val text: String = "",
    val isStreaming: Boolean = false,
    val stopReason: String? = null,
)

object ChatTimelineReducer {
    fun apply(turn: AssistantTurn, event: AcpEvent): AssistantTurn = when (event) {
        is AcpEvent.ThoughtChunk -> turn.copy(thoughtText = turn.thoughtText + event.text, isStreaming = true)
        is AcpEvent.ToolCallUpdated -> {
            val incoming = event.toolCall
            val existing = turn.toolCalls.indexOfFirst { it.id == incoming.id }
            val call = TimelineToolCall(
                id = incoming.id,
                title = incoming.title,
                kind = incoming.kind ?: "other",
                status = incoming.status.toTimelineStatus(),
                summary = incoming.summary ?: turn.toolCalls.getOrNull(existing)?.summary,
                diffText = incoming.summary?.takeIf(::looksLikeDiff)
                    ?: turn.toolCalls.getOrNull(existing)?.diffText,
            )
            val calls = turn.toolCalls.toMutableList()
            if (existing < 0) calls += call else calls[existing] = call
            turn.copy(toolCalls = calls, isStreaming = true)
        }
        is AcpEvent.PlanUpdated -> turn.copy(
            planSteps = event.entries.map { TimelinePlanStep(it.content, it.status ?: "pending") },
            isStreaming = true,
        )
        is AcpEvent.TextChunk -> turn.copy(text = turn.text + event.text, isStreaming = true)
        is AcpEvent.TurnCompleted -> finishOutstandingTools(turn.copy(isStreaming = false, stopReason = event.stopReason))
        is AcpEvent.SessionReady -> turn.copy(modelName = event.currentModelId ?: turn.modelName)
        else -> turn
    }

    fun finishOutstandingTools(turn: AssistantTurn): AssistantTurn = turn.copy(
        toolCalls = turn.toolCalls.map { call ->
            if (call.status == AcpToolCallStatus.PENDING || call.status == AcpToolCallStatus.IN_PROGRESS) {
                call.copy(status = AcpToolCallStatus.FAILED, summary = call.summary ?: "Turn ended before this action finished")
            } else call
        },
    )

    private fun AcpToolStatus.toTimelineStatus(): AcpToolCallStatus = when (this) {
        AcpToolStatus.PENDING -> AcpToolCallStatus.PENDING
        AcpToolStatus.IN_PROGRESS -> AcpToolCallStatus.IN_PROGRESS
        AcpToolStatus.COMPLETED -> AcpToolCallStatus.COMPLETED
        AcpToolStatus.FAILED -> AcpToolCallStatus.FAILED
    }

    private fun looksLikeDiff(text: String): Boolean =
        text.lineSequence().any { it.startsWith("diff --git ") || it.startsWith("@@ ") }
}
