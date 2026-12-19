package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.acp.AcpModelInfo
import dev.nazatric.kubedroid.agent.acp.AcpSlashCommand
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
import dev.nazatric.kubedroid.core.agent.AssistantTurn
import dev.nazatric.kubedroid.core.agent.ChatTimelineReducer

internal fun canUseAcpChat(linuxReady: Boolean, installStatus: AgentInstallStatus?): Boolean =
    linuxReady && installStatus == AgentInstallStatus.INSTALLED

internal fun permissionOptionForAction(options: List<Pair<String, String>>, allowAlways: Boolean): String? {
    if (allowAlways) return options.firstOrNull { it.first == "allow_always" }?.first
    return options.firstOrNull { it.first.contains("allow", true) || it.second.contains("allow", true) }?.first
        ?: options.firstOrNull { !it.first.contains("deny", true) && !it.first.contains("reject", true) }?.first
}

internal data class ChatStateUpdate(val state: ChatAgentState, val nextMessageId: Long)

/** Small deterministic reducer keeps live ACP rendering independent from Compose. */
internal object ChatAcpStateReducer {
    fun apply(current: ChatAgentState, event: AcpEvent, nextMessageId: Long): ChatStateUpdate = when (event) {
        is AcpEvent.ConnectionStateChanged -> ChatStateUpdate(
            current.copy(
                connection = event.state,
                errorMessage = if (event.state == AcpConnectionState.CONNECTING || event.state == AcpConnectionState.READY) null else current.errorMessage,
                technicalDetail = if (event.state == AcpConnectionState.CONNECTING || event.state == AcpConnectionState.READY) null else current.technicalDetail,
                permission = if (event.state is AcpConnectionState.ERROR || event.state == AcpConnectionState.DISCONNECTED) null else current.permission,
                watchdogAgentName = if (event.state != AcpConnectionState.BUSY) null else current.watchdogAgentName,
                watchdogHint = if (event.state != AcpConnectionState.BUSY) null else current.watchdogHint,
                watchdogDetails = if (event.state != AcpConnectionState.BUSY) null else current.watchdogDetails,
            ),
            nextMessageId,
        )
        is AcpEvent.SessionReady -> ChatStateUpdate(
            current.copy(
                availableModels = event.availableModels,
                currentModelId = event.currentModelId,
                availableModes = event.availableModes,
                currentModeId = event.currentModeId,
            ), nextMessageId,
        )
        is AcpEvent.ModelChanged -> ChatStateUpdate(current.copy(currentModelId = event.modelId), nextMessageId)
        is AcpEvent.Watchdog -> ChatStateUpdate(
            current.copy(watchdogAgentName = event.agentName, watchdogHint = event.hint, watchdogDetails = event.details),
            nextMessageId,
        )
        is AcpEvent.CurrentModeUpdated -> ChatStateUpdate(current.copy(currentModeId = event.modeId), nextMessageId)
        is AcpEvent.ConfigOptionsUpdated -> ChatStateUpdate(current.copy(configOptions = event.options), nextMessageId)
        is AcpEvent.CommandsUpdated -> ChatStateUpdate(current.copy(commands = event.commands), nextMessageId)
        is AcpEvent.TextChunk, is AcpEvent.ThoughtChunk, is AcpEvent.ToolCallUpdated, is AcpEvent.PlanUpdated, is AcpEvent.TurnCompleted -> {
            val turnEvent = event
            val messages = current.messages.toMutableList()
            val lastUserIndex = messages.indexOfLast { !it.assistant }
            val latestAssistantIndex = messages.indexOfLast { it.assistant }
            val index = latestAssistantIndex.takeIf { it > lastUserIndex } ?: -1
            val existing = messages.getOrNull(index)
            val turn = existing?.toAssistantTurn() ?: AssistantTurn(
                id = nextMessageId.toString(),
                agentName = dev.nazatric.kubedroid.core.agent.AgentCatalog.get(current.agentId).name,
                modelName = current.availableModels.firstOrNull { it.id == current.currentModelId }?.name ?: current.currentModelId,
            )
            val updated = ChatTimelineReducer.apply(turn, turnEvent)
            val line = updated.toChatLine(existing?.id ?: nextMessageId)
            if (index >= 0) messages[index] = line else messages += line
            ChatStateUpdate(current.copy(messages = messages, errorMessage = null, permission = if (event is AcpEvent.TurnCompleted) null else current.permission, watchdogAgentName = null, watchdogHint = null, watchdogDetails = null), if (existing == null) nextMessageId + 1 else nextMessageId)
        }
        is AcpEvent.PermissionRequested -> ChatStateUpdate(
            current.copy(permission = ChatPermission(event.requestId, event.title, event.detail, event.options.map { it.optionId to it.name })),
            nextMessageId,
        )
        is AcpEvent.EmptyTurn -> {
            val messages = current.messages.toMutableList()
            val lastUserIndex = messages.indexOfLast { !it.assistant }
            val lastAssistantIndex = messages.indexOfLast { it.assistant }.takeIf { it > lastUserIndex } ?: -1
            val existing = messages.getOrNull(lastAssistantIndex)
            val line = ChatLine(
                id = existing?.id ?: nextMessageId,
                text = "The agent finished without a reply.",
                assistant = true,
                agentName = existing?.agentName ?: dev.nazatric.kubedroid.core.agent.AgentCatalog.get(current.agentId).name,
                modelName = existing?.modelName ?: current.availableModels.firstOrNull { it.id == current.currentModelId }?.name ?: current.currentModelId,
                thoughtText = existing?.thoughtText.orEmpty(),
                toolCalls = existing?.toolCalls.orEmpty(),
                planSteps = existing?.planSteps.orEmpty(),
                stopReason = event.stopReason,
            )
            if (lastAssistantIndex >= 0) messages[lastAssistantIndex] = line else messages += line
            ChatStateUpdate(current.copy(messages = messages, technicalDetail = event.details.take(3_500), permission = null), if (existing == null) nextMessageId + 1 else nextMessageId)
        }
        is AcpEvent.TurnFailed -> {
            val messages = current.messages.toMutableList()
            val lastUserIndex = messages.indexOfLast { !it.assistant }
            val assistantIndex = messages.indexOfLast { it.assistant }.takeIf { it > lastUserIndex } ?: -1
            if (assistantIndex >= 0) {
                val old = messages[assistantIndex]
                messages[assistantIndex] = ChatTimelineReducer.finishOutstandingTools(
                    old.toAssistantTurn().copy(isStreaming = false, stopReason = "error"),
                ).toChatLine(old.id)
            }
            ChatStateUpdate(
                current.copy(
                    messages = messages,
                    errorMessage = event.userMessage,
                    technicalDetail = event.details.take(3_500),
                    permission = null,
                ),
                nextMessageId,
            )
        }
        is AcpEvent.ErrorOccurred -> ChatStateUpdate(current.copy(errorMessage = event.userMessage, technicalDetail = event.technicalDetail?.take(3_500), permission = null), nextMessageId)
        else -> ChatStateUpdate(current, nextMessageId)
    }

    private fun ChatLine.toAssistantTurn() = AssistantTurn(
        id = id.toString(), agentName = agentName, modelName = modelName, thoughtText = thoughtText,
        toolCalls = toolCalls, planSteps = planSteps, text = text, isStreaming = isStreaming, stopReason = stopReason,
    )

    private fun AssistantTurn.toChatLine(messageId: Long) = ChatLine(
        id = messageId, text = text, assistant = true, agentName = agentName, modelName = modelName,
        thoughtText = thoughtText, toolCalls = toolCalls, planSteps = planSteps, isStreaming = isStreaming,
        stopReason = stopReason,
    )
}
