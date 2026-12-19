package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.agent.acp.AcpBridgeSupervisor
import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.acp.AcpModelInfo
import dev.nazatric.kubedroid.agent.acp.AcpSlashCommand
import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import dev.nazatric.kubedroid.core.agent.AgentCatalog
import dev.nazatric.kubedroid.core.agent.AgentId
import dev.nazatric.kubedroid.core.agent.AssistantTurn
import dev.nazatric.kubedroid.core.agent.ChatRole
import dev.nazatric.kubedroid.core.agent.ProviderKeyVault
import dev.nazatric.kubedroid.core.agent.TimelinePlanStep
import dev.nazatric.kubedroid.core.agent.TimelineToolCall
import dev.nazatric.kubedroid.core.runtime.AcpWorkspaceFsHandler
import dev.nazatric.kubedroid.core.runtime.AcpProcessTransport
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentController
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ChatLine(
    val id: Long,
    val text: String,
    val assistant: Boolean,
    val agentName: String? = null,
    val modelName: String? = null,
    val thoughtText: String = "",
    val toolCalls: List<TimelineToolCall> = emptyList(),
    val planSteps: List<TimelinePlanStep> = emptyList(),
    val isStreaming: Boolean = false,
    val stopReason: String? = null,
) {
    fun toAssistantTurn() = AssistantTurn(
        id = id.toString(), role = ChatRole.ASSISTANT, agentName = agentName, modelName = modelName,
        thoughtText = thoughtText, toolCalls = toolCalls, planSteps = planSteps, text = text,
        isStreaming = isStreaming, stopReason = stopReason,
    )
}

internal data class ChatPermission(
    val requestId: String,
    val title: String,
    val detail: String?,
    val options: List<Pair<String, String>>,
)
internal data class ParallelChatSessionState(
    val id: String,
    val connection: AcpConnectionState = AcpConnectionState.CONNECTING,
    val output: String = "",
    val error: String? = null,
)

internal data class ChatAgentState(
    val agentId: AgentId = AcpAgentSpec.OPENCODE.agentId,
    val connection: AcpConnectionState = AcpConnectionState.DISCONNECTED,
    val messages: List<ChatLine> = emptyList(),
    val permission: ChatPermission? = null,
    val errorMessage: String? = null,
    val technicalDetail: String? = null,
    val availableModels: List<AcpModelInfo> = emptyList(),
    val currentModelId: String? = null,
    val commands: List<AcpSlashCommand> = emptyList(),
    val availableModes: List<dev.nazatric.kubedroid.agent.acp.AcpModeInfo> = emptyList(),
    val currentModeId: String? = null,
    val configOptions: List<dev.nazatric.kubedroid.agent.acp.AcpConfigOption> = emptyList(),
    val watchdogAgentName: String? = null,
    val watchdogHint: String? = null,
    val watchdogDetails: String? = null,
)

/** Bridges the compact chat surface to the real stdio ACP process. */
internal class ChatAcpController(
    private val scope: CoroutineScope,
    private val linux: LinuxEnvironmentController,
    private val commandRunner: LinuxCommandRunner,
    private val vault: ProviderKeyVault,
    private val activeDirectory: () -> File,
    initialMessages: List<WorkspaceMessage> = emptyList(),
    private val mcpServers: () -> List<dev.nazatric.kubedroid.agent.mcp.McpServerConfig> = { emptyList() },
    private val liveDesktopContext: suspend () -> String = { "" },
    private val diagnostic: (String, String) -> Unit = { _, _ -> },
) {
    private val mutableState = MutableStateFlow(ChatAgentState(messages = initialMessages.map { it.toChatLine() }))
    val state: StateFlow<ChatAgentState> = mutableState.asStateFlow()
    private var promptJob: Job? = null
    private var eventJob: Job? = null
    private var pendingPrompt: String? = null
    private var pendingHandoffContext: String? = null
    private var projectInstructions: String? = null
    private var projectInstructionsDirectory: String? = null
    private var nextId = initialMessages.maxOfOrNull { it.id }?.plus(1L) ?: 1L
    private val supervisorPool = dev.nazatric.kubedroid.agent.acp.AcpSessionPool<AcpBridgeSupervisor>()
    private val supervisor = supervisorPool.add("primary") { createSupervisor(activeDirectory()) }
    private val parallelEventJobs = mutableMapOf<String, Job>()
    private val mutableParallelSessionIds = MutableStateFlow<List<String>>(emptyList())
    val parallelSessionIdsState: StateFlow<List<String>> = mutableParallelSessionIds.asStateFlow()
    private val mutableParallelSessions = MutableStateFlow<List<ParallelChatSessionState>>(emptyList())
    val parallelSessions: StateFlow<List<ParallelChatSessionState>> = mutableParallelSessions.asStateFlow()
    private val mutableParallelEvents = kotlinx.coroutines.flow.MutableSharedFlow<Pair<String, AcpEvent>>(extraBufferCapacity = 128)
    val parallelEvents: kotlinx.coroutines.flow.SharedFlow<Pair<String, AcpEvent>> = mutableParallelEvents

    private fun createSupervisor(workspaceDirectory: File) = AcpBridgeSupervisor(
        scope = scope,
        transportFactory = dev.nazatric.kubedroid.agent.acp.AcpTransportFactory { agent, cwd ->
            val catalogAgent = AgentCatalog.get(agent.agentId)
            check(commandRunner.run("command -v ${catalogAgent.binaryName} >/dev/null 2>&1", File(cwd)).success) {
                "${catalogAgent.name} is not installed"
            }
            AcpProcessTransport.launch(linux, agent, File(cwd), vault.environment(), vault::redact) { event, detail ->
                diagnostic(event, vault.redact(detail).take(1_024))
            }
        },
        requestHandler = AcpWorkspaceFsHandler(workspaceDirectory),
        mcpServers = mcpServers,
        handshakeRecovery = { agent, cwd ->
            val repairConfig = if (agent.agentId == AcpAgentSpec.OPENCODE.agentId) {
                " && if [ -f /workspace/.opencode/opencode.json ] && ! python3 -c 'import json,sys; json.load(open(sys.argv[1], encoding=\"utf-8\"))' /workspace/.opencode/opencode.json; then mv /workspace/.opencode/opencode.json /workspace/.opencode/opencode.json.kubedroid-corrupt; fi"
            } else ""
            withContext(Dispatchers.IO) {
                commandRunner.run("mkdir -p /workspace$repairConfig && test -d /workspace", File(cwd), timeoutSeconds = 8).success
            }
        },
    )

    init {
        eventJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            supervisor.events.collect(::handleEvent)
        }
    }

    fun select(agentId: AgentId) {
        if (!AcpAgentSpec.forAgent(agentId).supportsAcp || agentId == mutableState.value.agentId) return
        pendingHandoffContext = ChatConversationHandoff.build(mutableState.value.messages)?.let(vault::redact)
        supervisor.disconnect()
        mutableState.value = mutableState.value.copy(
            agentId = agentId,
            connection = AcpConnectionState.DISCONNECTED,
            permission = null,
            errorMessage = null,
            technicalDetail = null,
            availableModels = emptyList(),
            currentModelId = null,
            commands = emptyList(),
            availableModes = emptyList(),
            currentModeId = null,
            configOptions = emptyList(),
        )
    }

    fun connect() {
        val connection = mutableState.value.connection
        if (connection == AcpConnectionState.CONNECTING || connection == AcpConnectionState.READY || connection == AcpConnectionState.BUSY || connection == AcpConnectionState.RECONNECTING) return
        val agent = AcpAgentSpec.forAgent(mutableState.value.agentId)
        val status = linux.state.value
        if (!agent.supportsAcp || status.activeDistro == null || status.useBasicShell) return
        val directory = activeDirectory()
        mutableState.value = ChatAgentUiPolicy.beginConnecting(mutableState.value)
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

    fun setModel(modelId: String) {
        scope.launch(Dispatchers.IO) {
            try {
                if (!supervisor.setModel(modelId)) {
                    mutableState.value = mutableState.value.copy(errorMessage = "This agent cannot change models in the current session.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.value = mutableState.value.copy(errorMessage = failure.message ?: "Could not switch models")
            }
        }
    }

    fun setProjectInstructions(projectDirectory: File, instructions: String?) {
        projectInstructionsDirectory = projectDirectory.canonicalPath
        projectInstructions = instructions?.trim()?.takeIf(String::isNotBlank)?.let(vault::redact)?.take(64 * 1024)
    }

    fun clear() { mutableState.value = mutableState.value.copy(messages = emptyList(), errorMessage = null, technicalDetail = null) }

    fun cancel() {
        scope.launch {
            runCatching { supervisor.cancelCurrentTurn() }
            kotlinx.coroutines.delay(3_000)
            if (supervisor.state.value == AcpConnectionState.BUSY) {
                diagnostic("force_restart", "cancel was not acknowledged within 3 seconds")
                runCatching { supervisor.forceRestart() }
            }
        }
    }

    /** Opens another independent ACP connection on an already isolated Git worktree. */
    fun openParallelSession(sessionId: String, agentId: AgentId, worktreeDirectory: File): Boolean {
        if (!AcpAgentSpec.forAgent(agentId).supportsAcp || !worktreeDirectory.isDirectory) return false
        val capability = AcpAgentSpec.forAgent(agentId)
        val bridge = runCatching { supervisorPool.add(sessionId) { createSupervisor(worktreeDirectory.canonicalFile) } }.getOrNull() ?: return false
        mutableParallelSessionIds.value = supervisorPool.ids().filterNot { it == "primary" }
        mutableParallelSessions.value = mutableParallelSessions.value + ParallelChatSessionState(sessionId)
        parallelEventJobs[sessionId] = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            bridge.events.collect { event ->
                mutableParallelEvents.emit(sessionId to event)
                mutableParallelSessions.value = mutableParallelSessions.value.map { session ->
                    if (session.id != sessionId) session else when (event) {
                        is AcpEvent.ConnectionStateChanged -> session.copy(connection = event.state, error = if (event.state == AcpConnectionState.READY) null else session.error)
                        is AcpEvent.TextChunk -> session.copy(output = (session.output + event.text).takeLast(4_000))
                        is AcpEvent.ErrorOccurred -> session.copy(error = event.userMessage)
                        else -> session
                    }
                }
            }
        }
        scope.launch(Dispatchers.IO) { bridge.connect(capability, worktreeDirectory.canonicalPath, protocolCwd = "/workspace") }
        return true
    }

    fun parallelSessionIds(): List<String> = supervisorPool.ids().filterNot { it == "primary" }

    fun sendParallelPrompt(sessionId: String, text: String) {
        if (text.isBlank()) return
        val bridge = supervisorPool.get(sessionId) ?: return
        mutableParallelSessions.value = mutableParallelSessions.value.map { if (it.id == sessionId) it.copy(output = "", error = null) else it }
        scope.launch(Dispatchers.IO) { runCatching { bridge.sendPrompt(text.trim()) }.onFailure { failure ->
            mutableParallelSessions.value = mutableParallelSessions.value.map { if (it.id == sessionId) it.copy(error = failure.message ?: "The agent could not finish") else it }
        } }
    }

    fun closeParallelSession(sessionId: String): Boolean {
        if (sessionId == "primary") return false
        parallelEventJobs.remove(sessionId)?.cancel()
        val removed = supervisorPool.remove(sessionId)
        mutableParallelSessionIds.value = supervisorPool.ids().filterNot { it == "primary" }
        mutableParallelSessions.value = mutableParallelSessions.value.filterNot { it.id == sessionId }
        return removed
    }

    fun answerPermission(optionId: String?) {
        val permission = mutableState.value.permission ?: return
        mutableState.value = mutableState.value.copy(permission = null)
        scope.launch { supervisor.respondToPermission(permission.requestId, optionId) }
    }

    fun close() { parallelEventJobs.values.forEach { it.cancel() }; parallelEventJobs.clear(); supervisorPool.close(); promptJob?.cancel(); eventJob?.cancel() }

    private fun sendReadyPrompt(text: String) {
        val current = mutableState.value
        mutableState.value = current.copy(messages = current.messages + ChatLine(nextId++, text, assistant = false), errorMessage = null, technicalDetail = null)
        val handoff = pendingHandoffContext
        val instructions = projectInstructions?.takeIf {
            runCatching { projectInstructionsDirectory == activeDirectory().canonicalPath }.getOrDefault(false)
        }
        pendingHandoffContext = null
        promptJob?.cancel()
        promptJob = scope.launch {
            try {
                val desktopContext = try {
                    liveDesktopContext().take(1_000)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    "Live desktop status could not be checked. Do not claim it is running."
                }
                val contextPrefix = listOfNotNull(
                    instructions?.let { "Project instructions from AGENTS.md:\n$it" },
                    handoff,
                    desktopContext.takeIf(String::isNotBlank),
                ).joinToString("\n\n")
                val wireText = if (contextPrefix.isBlank()) text else "$contextPrefix\n\nNew user request:\n$text"
                supervisor.sendPrompt(wireText)
            } catch (cancelled: CancellationException) {
                if (handoff != null) pendingHandoffContext = handoff
                throw cancelled
            } catch (failure: Exception) {
                if (handoff != null) pendingHandoffContext = handoff
                if (mutableState.value.errorMessage == null) {
                    mutableState.value = mutableState.value.copy(
                        errorMessage = "The agent could not finish that message",
                        technicalDetail = failure.message?.let(vault::redact)?.take(3_500),
                    )
                }
            }
        }
    }

    private fun handleEvent(event: AcpEvent) {
        if (event is AcpEvent.Watchdog) diagnostic("watchdog", "agent=${event.agentName} hint=${event.hint}")
        val safeEvent = when (event) {
            is AcpEvent.ErrorOccurred -> event.copy(technicalDetail = event.technicalDetail?.let(vault::redact)?.take(3_500))
            is AcpEvent.EmptyTurn -> event.copy(details = vault.redact(event.details).take(3_500))
            is AcpEvent.TurnFailed -> event.copy(details = vault.redact(event.details).take(3_500))
            is AcpEvent.Watchdog -> event.copy(hint = vault.redact(event.hint).take(240), details = vault.redact(event.details).take(3_500))
            else -> event
        }
        val update = ChatAcpStateReducer.apply(mutableState.value, safeEvent, nextId)
        mutableState.value = update.state
        nextId = update.nextMessageId
        if (event is AcpEvent.ConnectionStateChanged && event.state == AcpConnectionState.READY) {
            pendingPrompt?.let { prompt -> pendingPrompt = null; sendReadyPrompt(prompt) }
        }
    }

    private fun WorkspaceMessage.toChatLine() = ChatLine(
        id, text, isAssistant, agentName, modelName, thoughtText, toolCalls, planSteps, isStreaming, stopReason,
    )
}
