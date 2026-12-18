package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.agent.acp.AcpBridgeSupervisor
import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import dev.nazatric.kubedroid.core.agent.AgentCatalog
import dev.nazatric.kubedroid.core.agent.AgentId
import dev.nazatric.kubedroid.core.agent.ProviderKeyVault
import dev.nazatric.kubedroid.core.runtime.AcpWorkspaceFsHandler
import dev.nazatric.kubedroid.core.runtime.AcpProcessTransport
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentController
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

internal data class ChatLine(val id: Long, val text: String, val assistant: Boolean)
internal data class ChatPermission(val requestId: String, val title: String, val options: List<Pair<String, String>>)
internal data class ChatAgentState(
    val agentId: AgentId = AcpAgentSpec.OPENCODE.agentId,
    val connection: AcpConnectionState = AcpConnectionState.DISCONNECTED,
    val messages: List<ChatLine> = emptyList(),
    val permission: ChatPermission? = null,
    val errorMessage: String? = null,
)

/** Bridges the compact chat surface to the real stdio ACP process. */
internal class ChatAcpController(
    private val scope: CoroutineScope,
    private val linux: LinuxEnvironmentController,
    private val commandRunner: LinuxCommandRunner,
    private val vault: ProviderKeyVault,
    private val activeDirectory: () -> File,
) {
    private val mutableState = MutableStateFlow(ChatAgentState())
    val state: StateFlow<ChatAgentState> = mutableState.asStateFlow()
    private var promptJob: Job? = null
    private var eventJob: Job? = null
    private var pendingPrompt: String? = null
    private var nextId = 1L
    private val supervisor = AcpBridgeSupervisor(
        scope = scope,
        transportFactory = dev.nazatric.kubedroid.agent.acp.AcpTransportFactory { agent, cwd ->
            val catalogAgent = AgentCatalog.get(agent.agentId)
            check(commandRunner.run("command -v ${catalogAgent.binaryName} >/dev/null 2>&1", activeDirectory()).success) {
                "${catalogAgent.name} is not installed"
            }
            AcpProcessTransport.launch(linux, agent, File(cwd), vault.environment(), vault::redact)
        },
        requestHandler = AcpWorkspaceFsHandler(activeDirectory()),
    )

    init {
        eventJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            supervisor.events.collect(::handleEvent)
        }
    }

    fun select(agentId: AgentId) {
        if (!AcpAgentSpec.forAgent(agentId).supportsAcp) return
        supervisor.disconnect()
        mutableState.value = ChatAgentState(agentId = agentId)
    }

    fun connect() {
        val connection = mutableState.value.connection
        if (connection == AcpConnectionState.CONNECTING || connection == AcpConnectionState.READY || connection == AcpConnectionState.BUSY || connection == AcpConnectionState.RECONNECTING) return
        val agent = AcpAgentSpec.forAgent(mutableState.value.agentId)
        val status = linux.state.value
        if (!agent.supportsAcp || status.activeDistro == null || status.useBasicShell) return
        val directory = activeDirectory()
        scope.launch(Dispatchers.IO) {
            supervisor.connect(agent, directory.absolutePath, protocolCwd = "/workspace")
        }
    }

    fun submit(text: String) {
        if (text.isBlank()) return
        val current = mutableState.value
        if (current.connection != AcpConnectionState.READY) {
            pendingPrompt = text.trim()
            if (current.connection == AcpConnectionState.DISCONNECTED || current.connection is AcpConnectionState.ERROR) connect()
            return
        }
        sendReadyPrompt(text.trim())
    }

    fun cancel() { scope.launch { supervisor.cancelCurrentTurn() } }

    fun answerPermission(optionId: String?) {
        val permission = mutableState.value.permission ?: return
        mutableState.value = mutableState.value.copy(permission = null)
        scope.launch { supervisor.respondToPermission(permission.requestId, optionId) }
    }

    fun close() { supervisor.close(); promptJob?.cancel(); eventJob?.cancel() }

    private fun sendReadyPrompt(text: String) {
        val current = mutableState.value
        mutableState.value = current.copy(messages = current.messages + ChatLine(nextId++, text, assistant = false), errorMessage = null)
        promptJob?.cancel()
        promptJob = scope.launch {
            runCatching { supervisor.sendPrompt(text) }
                .onFailure { failure ->
                    mutableState.value = mutableState.value.copy(errorMessage = failure.message ?: "The agent could not finish that message")
                }
        }
    }

    private fun handleEvent(event: AcpEvent) {
        val update = ChatAcpStateReducer.apply(mutableState.value, event, nextId)
        mutableState.value = update.state
        nextId = update.nextMessageId
        if (event is AcpEvent.ConnectionStateChanged && event.state == AcpConnectionState.READY) {
            pendingPrompt?.let { prompt ->
                pendingPrompt = null
                sendReadyPrompt(prompt)
            }
        }
    }
}
