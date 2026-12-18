package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus

internal fun canUseAcpChat(linuxReady: Boolean, installStatus: AgentInstallStatus?): Boolean =
    linuxReady && installStatus == AgentInstallStatus.INSTALLED

internal data class ChatStateUpdate(val state: ChatAgentState, val nextMessageId: Long)

/** Small deterministic reducer keeps live ACP rendering independent from Compose. */
internal object ChatAcpStateReducer {
    fun apply(current: ChatAgentState, event: AcpEvent, nextMessageId: Long): ChatStateUpdate = when (event) {
        is AcpEvent.ConnectionStateChanged -> ChatStateUpdate(
            current.copy(
                connection = event.state,
                errorMessage = if (event.state == AcpConnectionState.READY) null else current.errorMessage,
                permission = if (event.state is AcpConnectionState.ERROR || event.state == AcpConnectionState.DISCONNECTED) null else current.permission,
            ),
            nextMessageId,
        )
        is AcpEvent.TextChunk -> {
            val messages = current.messages.toMutableList()
            val last = messages.lastOrNull()
            if (last?.assistant == true) messages[messages.lastIndex] = last.copy(text = last.text + event.text)
            else messages += ChatLine(nextMessageId, event.text, assistant = true)
            ChatStateUpdate(current.copy(messages = messages, errorMessage = null), if (last?.assistant == true) nextMessageId else nextMessageId + 1)
        }
        is AcpEvent.PermissionRequested -> ChatStateUpdate(
            current.copy(permission = ChatPermission(event.requestId, event.title, event.options.map { it.optionId to it.name })),
            nextMessageId,
        )
        is AcpEvent.ErrorOccurred -> ChatStateUpdate(current.copy(errorMessage = event.userMessage), nextMessageId)
        else -> ChatStateUpdate(current, nextMessageId)
    }
}
