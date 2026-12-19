package dev.nazatric.kubedroid.agent.acp

sealed interface AcpConnectionState {
    data object DISCONNECTED : AcpConnectionState
    data object CONNECTING : AcpConnectionState
    data object READY : AcpConnectionState
    data object BUSY : AcpConnectionState
    data object RECONNECTING : AcpConnectionState
    data class ERROR(val userMessage: String) : AcpConnectionState
}

data class AcpModelInfo(val id: String, val name: String? = null)
data class AcpModeInfo(val id: String, val name: String? = null)
data class AcpPlanEntry(val content: String, val status: String? = null)
data class AcpSlashCommand(val name: String, val description: String? = null)
data class AcpConfigOption(val id: String, val name: String? = null, val currentValue: kotlinx.serialization.json.JsonElement? = null)
data class AcpPermissionOption(val optionId: String, val name: String, val kind: String? = null)

enum class AcpToolStatus { PENDING, IN_PROGRESS, COMPLETED, FAILED }

data class AcpToolCallInfo(
    val id: String,
    val title: String,
    val kind: String? = null,
    val status: AcpToolStatus = AcpToolStatus.PENDING,
    val summary: String? = null,
)

sealed interface AcpEvent {
    data class ConnectionStateChanged(val state: AcpConnectionState) : AcpEvent
    data class Initialized(val agentName: String?, val agentVersion: String?, val protocolVersion: Int) : AcpEvent
    data class SessionReady(
        val sessionId: String,
        val availableModels: List<AcpModelInfo> = emptyList(),
        val availableModes: List<AcpModeInfo> = emptyList(),
        val currentModelId: String? = null,
        val currentModeId: String? = null,
    ) : AcpEvent
    data class ModelChanged(val modelId: String) : AcpEvent
    data class Watchdog(val agentName: String, val hint: String, val details: String) : AcpEvent
    data class TextChunk(val sessionId: String, val text: String) : AcpEvent
    data class ThoughtChunk(val sessionId: String, val text: String) : AcpEvent
    data class ToolCallUpdated(val sessionId: String, val toolCall: AcpToolCallInfo) : AcpEvent
    data class PlanUpdated(val sessionId: String, val entries: List<AcpPlanEntry>) : AcpEvent
    data class CommandsUpdated(val sessionId: String, val commands: List<AcpSlashCommand>) : AcpEvent
    data class CurrentModeUpdated(val sessionId: String, val modeId: String?) : AcpEvent
    data class ConfigOptionsUpdated(val sessionId: String, val options: List<AcpConfigOption>) : AcpEvent
    data class EmptyTurn(val sessionId: String, val stopReason: String, val details: String) : AcpEvent
    data class TurnFailed(val sessionId: String, val userMessage: String, val details: String) : AcpEvent
    data class PermissionRequested(
        val requestId: String,
        val sessionId: String,
        val title: String,
        val detail: String? = null,
        val options: List<AcpPermissionOption> = emptyList(),
    ) : AcpEvent
    data class TurnCompleted(val sessionId: String, val stopReason: String) : AcpEvent
    data class ErrorOccurred(val userMessage: String, val technicalDetail: String? = null) : AcpEvent
}
