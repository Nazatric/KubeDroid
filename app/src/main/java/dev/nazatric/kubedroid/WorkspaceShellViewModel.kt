package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.PersistedChatMessage
import dev.nazatric.kubedroid.core.agent.TimelinePlanStep
import dev.nazatric.kubedroid.core.agent.TimelineToolCall
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceSession
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceState
import dev.nazatric.kubedroid.core.agent.PersistedPhoneToolsSettings
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
import dev.nazatric.kubedroid.core.agent.WorkspaceSession
import dev.nazatric.kubedroid.core.agent.WorkspaceStateStore
import dev.nazatric.kubedroid.core.runtime.LinuxDistro
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentControl
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentState
import dev.nazatric.kubedroid.core.runtime.NoOpRuntimeController
import dev.nazatric.kubedroid.core.runtime.RuntimeController
import dev.nazatric.kubedroid.core.terminal.TerminalSessionDisposer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WorkspaceMessage(
    val id: Long,
    val text: String,
    val isAssistant: Boolean = false,
    val agentName: String? = null,
    val modelName: String? = null,
    val thoughtText: String = "",
    val toolCalls: List<TimelineToolCall> = emptyList(),
    val planSteps: List<TimelinePlanStep> = emptyList(),
    val isStreaming: Boolean = false,
    val stopReason: String? = null,
)

enum class WorkspaceDestination { PROJECTS, AI_TOOLS, GITHUB, LINUX, SETTINGS }

internal object DeveloperToolsProbePolicy {
    fun result(observations: List<Boolean>, requiredFailures: Int): Boolean? {
        require(requiredFailures > 0)
        if (observations.any { it }) return true
        return false.takeIf { observations.size >= requiredFailures }
    }
}

internal object LinuxSheetPolicy {
    fun activeDistroStatus(state: LinuxEnvironmentState): String? =
        state.activeDistro?.takeIf { !state.useBasicShell }?.let { "${it.title} is active" }
    fun selectedDistroIsAction(state: LinuxEnvironmentState): Boolean =
        state.installedDistro != state.selectedDistro || state.activeDistro != state.selectedDistro || state.useBasicShell
}

internal object WorkspaceInteractionPolicy {
    fun shouldAutoStartDesktop(preferenceEnabled: Boolean, mode: WorkspaceMode, linuxReady: Boolean): Boolean =
        linuxReady && (preferenceEnabled || mode == WorkspaceMode.Screen)

    fun shouldShowInstallToolsOffer(linuxReady: Boolean, setupRunning: Boolean, hasDevTools: Boolean?, dismissed: Boolean): Boolean =
        linuxReady && !setupRunning && hasDevTools == false && !dismissed

    fun shouldDismissKeyboard(mode: WorkspaceMode, drawerOpen: Boolean, destination: WorkspaceDestination?): Boolean =
        mode != WorkspaceMode.Chat || drawerOpen || destination != null

    fun shouldPromptForRuntimeSwitch(state: LinuxEnvironmentState, targetBasicShell: Boolean): Boolean =
        if (targetBasicShell) !state.useBasicShell else state.useBasicShell || state.activeDistro != state.selectedDistro
}

internal object ChatAgentUiPolicy {
    fun beginConnecting(state: ChatAgentState): ChatAgentState = state.copy(
        connection = dev.nazatric.kubedroid.agent.acp.AcpConnectionState.CONNECTING,
        errorMessage = null,
        technicalDetail = null,
        permission = null,
    )

    fun installedChatAgents(statuses: Map<dev.nazatric.kubedroid.core.agent.AgentId, AgentInstallStatus>) =
        AcpAgentSpec.acpAgents.filter { statuses[it.agentId] == AgentInstallStatus.INSTALLED }

    fun shouldAutoConnect(mode: WorkspaceMode, linuxReady: Boolean, statuses: Map<dev.nazatric.kubedroid.core.agent.AgentId, AgentInstallStatus>): Boolean =
        mode == WorkspaceMode.Chat && linuxReady && installedChatAgents(statuses).isNotEmpty()
}

data class PhoneToolsPreferences(
    val enabled: Boolean = true,
    val alerts: Boolean = true,
    val workspaceFiles: Boolean = true,
    val deviceInfo: Boolean = true,
    val clipboard: Boolean = false,
    val desktopControl: Boolean = false,
    val filterExpanded: Boolean = false,
    val filter: String = "",
    val alertTestCount: Int = 0,
) {
    val activeCount: Int get() = listOf(alerts, workspaceFiles, deviceInfo, clipboard, desktopControl).count { enabled && it }
}

enum class ScreenPreviewMode { DESKTOP, WEB }
enum class ScreenPointerMode { TOUCH, TRACKPAD }

data class WorkspaceShellState(
    val sessions: List<WorkspaceSession> = emptyList(),
    val activeSessionId: String? = null,
    val mode: WorkspaceMode = WorkspaceMode.Chat,
    val darkTheme: Boolean = true,
    val keepAwake: Boolean = false,
    val messages: List<WorkspaceMessage> = emptyList(),
    val activeProjectName: String? = null,
    val toolsExpanded: Boolean = false,
    val destination: WorkspaceDestination? = null,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val phoneTools: PhoneToolsPreferences = PhoneToolsPreferences(),
    val screenMode: ScreenPreviewMode = ScreenPreviewMode.DESKTOP,
    val screenPointerMode: ScreenPointerMode = ScreenPointerMode.TOUCH,
    val screenFullscreen: Boolean = false,
    val screenWebAddress: String = "http://127.0.0.1:3000",
    val hasDevTools: Boolean? = null,
    val installToolsOfferDismissed: Boolean = false,
) {
    val shouldShowInstallToolsOffer: Boolean get() = hasDevTools == false && !installToolsOfferDismissed
}

/** Local workspace state is saved atomically; runtime actions are delegated to the service client. */
class WorkspaceShellViewModel(
    private val store: WorkspaceStateStore? = null,
    private val runtimeController: RuntimeController = NoOpRuntimeController(),
    private val terminalSessions: TerminalSessionDisposer? = null,
    private val linuxEnvironment: LinuxEnvironmentControl? = null,
) {
    private val initial = store?.load() ?: PersistedWorkspaceState.defaultState()
    private val mutableState = MutableStateFlow(initial.toShellState())
    val state: StateFlow<WorkspaceShellState> = mutableState.asStateFlow()
    val runtimeSnapshot = runtimeController.snapshot
    val linuxState: StateFlow<LinuxEnvironmentState> = linuxEnvironment?.state ?: MutableStateFlow(LinuxEnvironmentState())
    private var nextMessageId = initial.sessions.flatMap { it.messages }.maxOfOrNull { it.id }?.plus(1L) ?: 0L

    init {
        runtimeController.setKeepAwake(initial.keepAwake)
        runtimeController.updateSessionCount(initial.sessions.size)
    }

    fun createSession(): WorkspaceSession {
        val current = mutableState.value
        val nextSessionNumber = current.sessions.mapNotNull { it.title.removePrefix("Session ").toIntOrNull() }.maxOrNull()?.plus(1) ?: 1
        val session = WorkspaceSession.create(title = "Session $nextSessionNumber")
        mutableState.value = current.copy(
            sessions = current.sessions + session,
            activeSessionId = session.id,
            messages = emptyList(),
        )
        persist()
        return session
    }

    fun switchSession(sessionId: String) {
        val current = mutableState.value
        if (current.sessions.none { it.id == sessionId }) return
        val messages = loadMessagesFor(sessionId)
        mutableState.value = current.copy(activeSessionId = sessionId, messages = messages)
        persist()
    }

    fun deleteSession(sessionId: String): Boolean {
        val current = mutableState.value
        if (current.sessions.size <= 1) return false
        val removedIndex = current.sessions.indexOfFirst { it.id == sessionId }
        if (removedIndex < 0) return false
        val remaining = current.sessions.toMutableList().apply { removeAt(removedIndex) }
        val deletesActive = current.activeSessionId == sessionId
        val fallback = remaining[removedIndex.coerceAtMost(remaining.lastIndex)]
        terminalSessions?.closeSession(sessionId)
        mutableState.value = current.copy(
            sessions = remaining,
            activeSessionId = if (deletesActive) fallback.id else current.activeSessionId,
            messages = if (deletesActive) loadMessagesFor(fallback.id) else current.messages,
        )
        persist()
        return true
    }

    fun switchMode(mode: WorkspaceMode) {
        val current = mutableState.value
        mutableState.value = current.copy(mode = mode, screenFullscreen = if (mode == WorkspaceMode.Screen) current.screenFullscreen else false)
    }

    fun restartTerminalForShellChange() {
        terminalSessions?.restartAll()
    }

    fun toggleToolsBranch() {
        mutableState.value = mutableState.value.copy(toolsExpanded = !mutableState.value.toolsExpanded)
    }

    fun openDestination(destination: WorkspaceDestination) {
        mutableState.value = mutableState.value.copy(destination = destination)
    }

    fun openProjects() = openDestination(WorkspaceDestination.PROJECTS)
    fun openAiTools() = openDestination(WorkspaceDestination.AI_TOOLS)
    fun openGitHub() = openDestination(WorkspaceDestination.GITHUB)
    fun openLinux() = openDestination(WorkspaceDestination.LINUX)
    fun openSettings() = openDestination(WorkspaceDestination.SETTINGS)

    fun dismissDestination() {
        mutableState.value = mutableState.value.copy(destination = null)
    }

    fun clearChat() {
        updateChatMessages(emptyList())
    }

    fun executeLocalSlashCommand(input: String): Boolean = when (input.trim().substringBefore(' ').lowercase()) {
        "/clear" -> { clearChat(); true }
        "/new" -> { createSession(); true }
        "/terminal" -> { switchMode(WorkspaceMode.Terminal); true }
        else -> false
    }

    fun updateChatMessages(messages: List<WorkspaceMessage>) {
        mutableState.value = mutableState.value.copy(messages = messages)
        persist()
    }

    fun setActiveProject(name: String?) {
        mutableState.value = mutableState.value.copy(activeProjectName = name)
        persist()
    }

    fun setMcpServers(servers: List<McpServerConfig>) {
        mutableState.value = mutableState.value.copy(mcpServers = servers.distinctBy { it.name })
        persist()
    }

    fun updatePhoneTools(update: PhoneToolsPreferences.() -> PhoneToolsPreferences) {
        mutableState.value = mutableState.value.copy(phoneTools = mutableState.value.phoneTools.update())
        persist()
    }

    fun testPhoneAlert() {
        updatePhoneTools { copy(alertTestCount = alertTestCount + 1) }
    }

    fun addExtraServer(server: McpServerConfig) {
        if (server.name.isBlank() || (server.command.isNullOrBlank() && server.url.isNullOrBlank())) return
        setMcpServers(mutableState.value.mcpServers.filterNot { it.name == server.name } + server)
    }

    fun removeExtraServer(name: String) = setMcpServers(mutableState.value.mcpServers.filterNot { it.name == name })

    fun setExtraServerEnabled(name: String, enabled: Boolean) = setMcpServers(
        mutableState.value.mcpServers.map { if (it.name == name) it.copy(enabled = enabled) else it },
    )

    fun setHasDevTools(available: Boolean?) {
        val current = mutableState.value
        mutableState.value = current.copy(
            hasDevTools = available,
            installToolsOfferDismissed = if (available == null) false else current.installToolsOfferDismissed,
        )
    }

    fun dismissInstallToolsOffer() {
        mutableState.value = mutableState.value.copy(installToolsOfferDismissed = true)
    }

    fun setScreenMode(mode: ScreenPreviewMode) { mutableState.value = mutableState.value.copy(screenMode = mode) }
    fun toggleScreenPointerMode() {
        val next = if (mutableState.value.screenPointerMode == ScreenPointerMode.TOUCH) ScreenPointerMode.TRACKPAD else ScreenPointerMode.TOUCH
        mutableState.value = mutableState.value.copy(screenPointerMode = next)
    }
    fun setScreenFullscreen(fullscreen: Boolean) { mutableState.value = mutableState.value.copy(screenFullscreen = fullscreen) }
    fun setScreenWebAddress(value: String) {
        val normalized = dev.nazatric.kubedroid.gui.LocalWebPreviewSecurity.normalizeUrl(value) ?: value
        mutableState.value = mutableState.value.copy(screenWebAddress = normalized)
    }

    @Synchronized
    fun toggleTheme() {
        val updated = mutableState.value.copy(darkTheme = !mutableState.value.darkTheme)
        mutableState.value = updated
        persist()
    }

    fun setKeepAwake(enabled: Boolean) {
        mutableState.value = mutableState.value.copy(keepAwake = enabled)
        runtimeController.setKeepAwake(enabled)
        persist()
    }

    fun startRuntime() = runtimeController.start()
    fun stopRuntime() = runtimeController.stop()

    fun selectLinuxDistro(distro: LinuxDistro) = linuxEnvironment?.select(distro)
    fun useBasicShell() = linuxEnvironment?.useBasicShell()
    fun useInstalledLinux() = linuxEnvironment?.useInstalledLinux()
    fun startLinuxInstall() = linuxEnvironment?.startInstall()
    fun cancelLinuxInstall() = linuxEnvironment?.cancelInstall()
    fun resetLinux() = linuxEnvironment?.resetLinux()

    fun submitMessage(input: String): Boolean {
        val message = input.trim()
        if (message.isEmpty()) return false
        if (mutableState.value.activeSessionId == null) createSession()
        mutableState.value = mutableState.value.copy(
            messages = mutableState.value.messages + WorkspaceMessage(nextMessageId++, message),
        )
        persist()
        return true
    }

    @Synchronized
    private fun persist() {
        val current = mutableState.value
        val activeId = current.activeSessionId ?: current.sessions.first().id
        val sessionsWithCurrentMessages = current.sessions.map { session ->
            val messages = if (session.id == activeId) {
                current.messages.map { it.toPersisted() }
            } else {
                loadMessagesFor(session.id).map { it.toPersisted() }
            }
            PersistedWorkspaceSession(session.id, session.title, messages)
        }
        runCatching {
            store?.save(
                PersistedWorkspaceState(
                    darkTheme = current.darkTheme,
                    keepAwake = current.keepAwake,
                    activeSessionId = activeId,
                    sessions = sessionsWithCurrentMessages,
                    activeProjectName = current.activeProjectName,
                    mcpServers = current.mcpServers,
                    phoneTools = PersistedPhoneToolsSettings(
                        enabled = current.phoneTools.enabled,
                        alerts = current.phoneTools.alerts,
                        workspaceFiles = current.phoneTools.workspaceFiles,
                        deviceInfo = current.phoneTools.deviceInfo,
                        clipboard = current.phoneTools.clipboard,
                        desktopControl = current.phoneTools.desktopControl,
                        filter = current.phoneTools.filter,
                    ),
                ),
            )
        }
        runtimeController.updateSessionCount(current.sessions.size)
    }

    private fun WorkspaceMessage.toPersisted() = PersistedChatMessage(
        id = id, text = text, role = if (isAssistant) "assistant" else "user", agentName = agentName,
        modelName = modelName, thoughtText = thoughtText, toolCalls = toolCalls, planSteps = planSteps,
        isStreaming = isStreaming, stopReason = stopReason,
    )

    private fun loadMessagesFor(sessionId: String): List<WorkspaceMessage> =
        store?.load()?.sessions?.firstOrNull { it.id == sessionId }?.messages?.map { WorkspaceMessage(
            id = it.id, text = it.text, isAssistant = it.role == "assistant", agentName = it.agentName,
            modelName = it.modelName, thoughtText = it.thoughtText, toolCalls = it.toolCalls,
            planSteps = it.planSteps, isStreaming = it.isStreaming, stopReason = it.stopReason,
        ) }
            ?: emptyList()

    private fun PersistedWorkspaceState.toShellState(): WorkspaceShellState {
        val safe = if (sessions.isEmpty()) PersistedWorkspaceState.defaultState() else this
        val active = safe.sessions.firstOrNull { it.id == safe.activeSessionId } ?: safe.sessions.first()
        return WorkspaceShellState(
            sessions = safe.sessions.map { WorkspaceSession(it.id, it.title) },
            activeSessionId = active.id,
            darkTheme = safe.darkTheme,
            keepAwake = safe.keepAwake,
            messages = active.messages.map { WorkspaceMessage(
            id = it.id, text = it.text, isAssistant = it.role == "assistant", agentName = it.agentName,
            modelName = it.modelName, thoughtText = it.thoughtText, toolCalls = it.toolCalls,
            planSteps = it.planSteps, isStreaming = it.isStreaming, stopReason = it.stopReason,
        ) },
            activeProjectName = safe.activeProjectName,
            mcpServers = safe.mcpServers,
            phoneTools = PhoneToolsPreferences(
                enabled = safe.phoneTools.enabled,
                alerts = safe.phoneTools.alerts,
                workspaceFiles = safe.phoneTools.workspaceFiles,
                deviceInfo = safe.phoneTools.deviceInfo,
                clipboard = safe.phoneTools.clipboard,
                desktopControl = safe.phoneTools.desktopControl,
                filter = safe.phoneTools.filter,
            ),
        )
    }
}
