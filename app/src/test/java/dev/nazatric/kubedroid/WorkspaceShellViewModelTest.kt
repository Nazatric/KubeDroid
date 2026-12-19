package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.AgentCatalog
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
import dev.nazatric.kubedroid.core.agent.AiProvider
import dev.nazatric.kubedroid.core.agent.PersistedChatMessage
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceSession
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceState
import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.agent.WorkspaceStateStore
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.acp.AcpModelInfo
import dev.nazatric.kubedroid.agent.acp.AcpPermissionOption
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import dev.nazatric.kubedroid.core.runtime.LinuxDistro
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentControl
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentState
import dev.nazatric.kubedroid.core.runtime.RootfsInstallProgress
import dev.nazatric.kubedroid.core.runtime.RuntimeController
import dev.nazatric.kubedroid.core.runtime.RuntimeSnapshot
import dev.nazatric.kubedroid.core.terminal.TerminalSessionDisposer
import dev.nazatric.kubedroid.gui.LocalWebPreviewSecurity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceShellViewModelTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun startsWithVisibleDefaultSessionAndCreatesAndSwitchesSessions() {
        val model = WorkspaceShellViewModel()
        val first = model.state.value.sessions.single()
        assertEquals("Session 1", first.title)
        assertEquals(first.id, model.state.value.activeSessionId)
        val second = model.createSession()
        assertEquals("Session 2", second.title)
        assertEquals(second.id, model.state.value.activeSessionId)
        assertEquals(2, model.state.value.sessions.size)
        model.switchSession(first.id)
        assertEquals(first.id, model.state.value.activeSessionId)
        assertNotEquals(first.id, second.id)
    }

    @Test fun chatSelectorAndAutoConnectAreGatedByInstalledChatReadyAgent() {
        val statuses = AgentCatalog.all.associate { it.id to AgentInstallStatus.NOT_INSTALLED }
        assertTrue(ChatAgentUiPolicy.installedChatAgents(statuses).isEmpty())
        assertFalse(ChatAgentUiPolicy.shouldAutoConnect(WorkspaceMode.Chat, true, statuses))
        val opencode = statuses.toMutableMap().apply { put(AgentCatalog.get(dev.nazatric.kubedroid.core.agent.AgentId("opencode")).id, AgentInstallStatus.INSTALLED) }
        assertEquals(1, ChatAgentUiPolicy.installedChatAgents(opencode).size)
        assertTrue(ChatAgentUiPolicy.shouldAutoConnect(WorkspaceMode.Chat, true, opencode))
        assertFalse(ChatAgentUiPolicy.shouldAutoConnect(WorkspaceMode.Terminal, true, opencode))
    }

    @Test fun modelAndPermissionStateUpdatesAreActionable() {
        val initial = ChatAgentState()
        val withModels = ChatAcpStateReducer.apply(
            initial,
            AcpEvent.SessionReady("s1", availableModels = listOf(AcpModelInfo("model-1", "Model One")), currentModelId = "model-1"),
            10L,
        ).state
        assertEquals("model-1", withModels.currentModelId)
        assertEquals("model-2", ChatAcpStateReducer.apply(withModels, AcpEvent.ModelChanged("model-2"), 10L).state.currentModelId)
        val permissionState = ChatAcpStateReducer.apply(
            withModels,
            AcpEvent.PermissionRequested("request-1", "s1", "Run command", "Run tests", listOf(AcpPermissionOption("allow_once", "Allow once"))),
            10L,
        ).state
        assertEquals("Run tests", permissionState.permission?.detail)
        assertEquals("allow_once", permissionState.permission?.options?.single()?.first)
        val options = listOf("deny" to "Deny", "allow_once" to "Allow once", "allow_always" to "Always allow")
        assertEquals("allow_once", permissionOptionForAction(options, allowAlways = false))
        assertEquals("allow_always", permissionOptionForAction(options, allowAlways = true))
        assertNull(permissionOptionForAction(listOf("deny" to "Deny"), allowAlways = false))
        assertNull(permissionState.copy(permission = null).permission)
    }

    @Test fun phoneToolsExposeOptInActionsServersAndFiltering() {
        val store = WorkspaceStateStore(temporaryFolder.newFolder("phone-tools"))
        val model = WorkspaceShellViewModel(store = store)
        val initial = model.state.value.phoneTools
        assertTrue(initial.enabled)
        assertTrue(initial.alerts && initial.workspaceFiles && initial.deviceInfo)
        assertFalse(initial.clipboard)
        assertEquals(3, initial.activeCount)
        model.updatePhoneTools { copy(clipboard = true, desktopControl = true, filterExpanded = true, filter = "desktop.*") }
        model.testPhoneAlert()
        val extra = McpServerConfig("local", url = "http://127.0.0.1:6000/mcp")
        model.addExtraServer(extra)
        model.setExtraServerEnabled("local", false)
        assertEquals(1, model.state.value.phoneTools.alertTestCount)
        assertTrue(model.state.value.phoneTools.filterExpanded)
        assertTrue(model.state.value.phoneTools.desktopControl)
        assertEquals("desktop.*", model.state.value.phoneTools.filter)
        assertFalse(model.state.value.mcpServers.single().enabled)
        model.removeExtraServer("local")
        assertTrue(model.state.value.mcpServers.isEmpty())
        val restored = WorkspaceShellViewModel(store = store).state.value.phoneTools
        assertTrue(restored.clipboard)
        assertTrue(restored.desktopControl)
        assertEquals("desktop.*", restored.filter)
    }

    @Test fun linuxSheetShowsActiveDistroAsStatusRatherThanAnAction() {
        val active = LinuxEnvironmentState(selectedDistro = LinuxDistro.UBUNTU, installedDistro = LinuxDistro.UBUNTU, activeDistro = LinuxDistro.UBUNTU)
        assertEquals("Ubuntu is active", LinuxSheetPolicy.activeDistroStatus(active))
        assertFalse(LinuxSheetPolicy.selectedDistroIsAction(active))
        assertNull(LinuxSheetPolicy.activeDistroStatus(active.copy(useBasicShell = true)))
        assertFalse(WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(active, targetBasicShell = false))
        assertTrue(WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(active, targetBasicShell = true))
        assertTrue(WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(active.copy(useBasicShell = true), targetBasicShell = false))
        assertFalse(WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(active.copy(useBasicShell = true), targetBasicShell = true))
        assertTrue(WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(active.copy(selectedDistro = LinuxDistro.ALPINE), targetBasicShell = false))
    }

    @Test fun screenModePointerFullscreenAndLocalUrlSettingsUpdate() {
        val model = WorkspaceShellViewModel()
        assertEquals(ScreenPreviewMode.DESKTOP, model.state.value.screenMode)
        model.setScreenMode(ScreenPreviewMode.WEB)
        model.toggleScreenPointerMode()
        model.setScreenFullscreen(true)
        model.setScreenWebAddress("3000")
        assertEquals(ScreenPreviewMode.WEB, model.state.value.screenMode)
        assertEquals(ScreenPointerMode.TRACKPAD, model.state.value.screenPointerMode)
        assertTrue(model.state.value.screenFullscreen)
        assertEquals("http://127.0.0.1:3000", model.state.value.screenWebAddress)
        model.setScreenWebAddress("https://example.com")
        assertEquals("https://example.com", model.state.value.screenWebAddress)
        assertEquals("http://127.0.0.1:5173", LocalWebPreviewSecurity.normalizeUrl(":5173"))
    }

    @Test fun developerToolsProbeRequiresStableMissingResultsButAcceptsFirstSuccess() {
        assertEquals(null, DeveloperToolsProbePolicy.result(listOf(false), requiredFailures = 5))
        assertEquals(true, DeveloperToolsProbePolicy.result(listOf(false, true), requiredFailures = 5))
        assertEquals(false, DeveloperToolsProbePolicy.result(List(5) { false }, requiredFailures = 5))
        assertEquals(null, DeveloperToolsProbePolicy.result(List(5) { false }, requiredFailures = 90))
        assertEquals(false, DeveloperToolsProbePolicy.result(List(90) { false }, requiredFailures = 90))
    }

    @Test fun installToolsOfferAppearsOnlyAfterConfirmedMissingToolsAndCanBeDismissed() {
        val model = WorkspaceShellViewModel()
        assertFalse(model.state.value.shouldShowInstallToolsOffer)
        model.setHasDevTools(false)
        assertTrue(model.state.value.shouldShowInstallToolsOffer)
        model.dismissInstallToolsOffer()
        assertFalse(model.state.value.shouldShowInstallToolsOffer)
        model.setHasDevTools(null)
        assertFalse(model.state.value.shouldShowInstallToolsOffer)
        model.setHasDevTools(false)
        assertTrue(model.state.value.shouldShowInstallToolsOffer)
        model.setHasDevTools(true)
        assertFalse(model.state.value.shouldShowInstallToolsOffer)
        assertFalse(WorkspaceInteractionPolicy.shouldShowInstallToolsOffer(true, true, false, false))
        assertFalse(WorkspaceInteractionPolicy.shouldShowInstallToolsOffer(false, false, false, false))
        assertTrue(WorkspaceInteractionPolicy.shouldShowInstallToolsOffer(true, false, false, false))
        assertFalse(WorkspaceInteractionPolicy.shouldShowInstallToolsOffer(true, false, true, false))
        assertFalse(WorkspaceInteractionPolicy.shouldShowInstallToolsOffer(true, false, false, true))
        assertFalse(WorkspaceInteractionPolicy.shouldAutoStartDesktop(false, WorkspaceMode.Chat, true))
        assertTrue(WorkspaceInteractionPolicy.shouldAutoStartDesktop(true, WorkspaceMode.Chat, true))
        assertTrue(WorkspaceInteractionPolicy.shouldAutoStartDesktop(false, WorkspaceMode.Screen, true))
        assertFalse(WorkspaceInteractionPolicy.shouldAutoStartDesktop(true, WorkspaceMode.Chat, false))
        assertFalse(WorkspaceInteractionPolicy.shouldDismissKeyboard(WorkspaceMode.Chat, false, null))
        assertTrue(WorkspaceInteractionPolicy.shouldDismissKeyboard(WorkspaceMode.Terminal, false, null))
        assertTrue(WorkspaceInteractionPolicy.shouldDismissKeyboard(WorkspaceMode.Chat, true, null))
        assertTrue(WorkspaceInteractionPolicy.shouldDismissKeyboard(WorkspaceMode.Chat, false, WorkspaceDestination.PROJECTS))
    }

    @Test fun restoresSessionsMessagesThemeAndKeepAwakeFromStore() {
        val directory = temporaryFolder.newFolder("restore")
        WorkspaceStateStore(directory).save(PersistedWorkspaceState(
            darkTheme = false, keepAwake = true, activeSessionId = "saved-session",
            sessions = listOf(PersistedWorkspaceSession("saved-session", "Saved", listOf(PersistedChatMessage(8L, "Saved line")))),
        ))
        val model = WorkspaceShellViewModel(store = WorkspaceStateStore(directory))
        assertEquals("saved-session", model.state.value.activeSessionId)
        assertEquals("Saved", model.state.value.sessions.single().title)
        assertEquals("Saved line", model.state.value.messages.single().text)
        assertFalse(model.state.value.darkTheme)
        assertTrue(model.state.value.keepAwake)
    }

    @Test fun persistsActiveProjectAcrossModelRestart() {
        val store = WorkspaceStateStore(temporaryFolder.newFolder("active-project"))
        WorkspaceShellViewModel(store = store).setActiveProject("demo")
        assertEquals("demo", WorkspaceShellViewModel(store = store).state.value.activeProjectName)
    }

    @Test fun persistsMcpServerConfigurationAcrossModelRestart() {
        val store = WorkspaceStateStore(temporaryFolder.newFolder("mcp-config"))
        val config = McpServerConfig("local-tools", command = "/usr/bin/mcp-local", args = listOf("--stdio"))
        WorkspaceShellViewModel(store = store).setMcpServers(listOf(config))
        assertEquals(listOf(config), WorkspaceShellViewModel(store = store).state.value.mcpServers)
    }

    @Test fun deletingSessionsKeepsFallbackAndClosesTerminal() {
        val disposer = RecordingTerminalSessionDisposer()
        val model = WorkspaceShellViewModel(terminalSessions = disposer)
        val first = model.state.value.sessions.single()
        val second = model.createSession()
        val third = model.createSession()
        assertTrue(model.deleteSession(third.id))
        assertEquals(listOf(first.id, second.id), model.state.value.sessions.map { it.id })
        assertEquals(second.id, model.state.value.activeSessionId)
        assertEquals(listOf(third.id), disposer.closed)
        assertTrue(model.deleteSession(first.id))
        assertEquals(listOf(second.id), model.state.value.sessions.map { it.id })
        assertEquals(listOf(third.id, first.id), disposer.closed)
    }

    @Test fun deletingSoleSessionIsIgnored() {
        val disposer = RecordingTerminalSessionDisposer()
        val model = WorkspaceShellViewModel(terminalSessions = disposer)
        val sole = model.state.value.sessions.single()
        assertFalse(model.deleteSession(sole.id))
        assertEquals(listOf(sole), model.state.value.sessions)
        assertTrue(disposer.closed.isEmpty())
    }

    @Test fun linuxSetupSelectsDistroFallsBackAndResetKeepsWorkspaceSessions() {
        val linux = RecordingLinuxEnvironment()
        val model = WorkspaceShellViewModel(linuxEnvironment = linux)
        val sessionsBefore = model.state.value.sessions
        assertEquals(LinuxDistro.UBUNTU, model.linuxState.value.selectedDistro)
        model.selectLinuxDistro(LinuxDistro.ALPINE)
        model.startLinuxInstall()
        assertEquals(RootfsInstallProgress.FETCHING_MANIFEST, model.linuxState.value.progress)
        linux.completeInstall(LinuxDistro.ALPINE)
        assertEquals(LinuxDistro.ALPINE, model.linuxState.value.installedDistro)
        model.useBasicShell()
        assertTrue(model.linuxState.value.useBasicShell)
        model.resetLinux()
        assertNull(model.linuxState.value.installedDistro)
        assertEquals(sessionsBefore, model.state.value.sessions)
        assertEquals(1, linux.resetCalls)
    }

    @Test fun switchingTabsKeepsOneModeValueInSync() {
        val model = WorkspaceShellViewModel()
        listOf(WorkspaceMode.Terminal, WorkspaceMode.Screen, WorkspaceMode.Chat).forEach { mode ->
            model.switchMode(mode); assertEquals(mode, model.state.value.mode)
        }
    }

    @Test fun chatConnectingClearsStaleErrorAndTechnicalDetailsImmediately() {
        val stale = ChatAgentState(
            connection = dev.nazatric.kubedroid.agent.acp.AcpConnectionState.ERROR("Could not connect"),
            errorMessage = "Could not connect",
            technicalDetail = "-32602 Invalid params",
        )
        val connecting = ChatAgentUiPolicy.beginConnecting(stale)
        assertEquals(dev.nazatric.kubedroid.agent.acp.AcpConnectionState.CONNECTING, connecting.connection)
        assertNull(connecting.errorMessage)
        assertNull(connecting.technicalDetail)
    }

    @Test fun devToolsBannerHidesAfterDetectionOrTap() {
        val model = WorkspaceShellViewModel()
        assertFalse(model.state.value.shouldShowInstallToolsOffer)
        model.setHasDevTools(false)
        assertTrue(model.state.value.shouldShowInstallToolsOffer)
        model.dismissInstallToolsOffer()
        assertFalse(model.state.value.shouldShowInstallToolsOffer)
        model.setHasDevTools(true)
        assertFalse(model.state.value.shouldShowInstallToolsOffer)
        model.setHasDevTools(null)
        model.setHasDevTools(false)
        assertTrue(model.state.value.shouldShowInstallToolsOffer)
    }

    @Test fun changingWorkspaceTabsAndAiToolsNeverRestartsTheLiveTerminal() {
        val sessions = RecordingTerminalSessionDisposer()
        val model = WorkspaceShellViewModel(terminalSessions = sessions)
        model.switchMode(WorkspaceMode.Terminal)
        model.switchMode(WorkspaceMode.Chat)
        model.switchMode(WorkspaceMode.Screen)
        model.openAiTools()
        model.dismissDestination()
        model.switchMode(WorkspaceMode.Terminal)
        assertEquals(0, sessions.restartCalls)
        model.restartTerminalForShellChange()
        assertEquals(1, sessions.restartCalls)
    }

    @Test fun leavingScreenExitsFullscreenAndKeepsWebAddressEditable() {
        val model = WorkspaceShellViewModel()
        model.switchMode(WorkspaceMode.Screen)
        model.setScreenFullscreen(true)
        assertTrue(model.state.value.screenFullscreen)
        model.setScreenWebAddress(":4317")
        assertEquals("http://127.0.0.1:4317", model.state.value.screenWebAddress)
        model.switchMode(WorkspaceMode.Terminal)
        assertFalse(model.state.value.screenFullscreen)
        assertEquals("http://127.0.0.1:4317", model.state.value.screenWebAddress)
    }

    @Test fun themeRuntimeAndSessionActionsPersistAndDelegate() {
        val runtime = RecordingRuntimeController()
        val store = WorkspaceStateStore(temporaryFolder.newFolder("delegation"))
        val model = WorkspaceShellViewModel(store = store, runtimeController = runtime)
        model.toggleTheme(); model.setKeepAwake(true); model.startRuntime(); model.stopRuntime()
        assertTrue(runtime.keepAwakeValues.last())
        assertEquals(1, runtime.startCalls); assertEquals(1, runtime.stopCalls)
        assertFalse(store.load().darkTheme); assertTrue(store.load().keepAwake)
        assertEquals(1, runtime.sessionCounts.last())
    }

    @Test fun submitsTrimmedLocalMessageAndIgnoresBlankInput() {
        val store = WorkspaceStateStore(temporaryFolder.newFolder("messages"))
        val model = WorkspaceShellViewModel(store = store)
        assertFalse(model.submitMessage(" \n\t "))
        assertTrue(model.submitMessage("  Hello workspace  "))
        assertEquals("Hello workspace", model.state.value.messages.single().text)
        assertEquals("Hello workspace", store.load().sessions.single().messages.single().text)
    }

    @Test fun drawerToolsBranchStartsCollapsedAndToggles() {
        val model = WorkspaceShellViewModel()
        assertFalse(model.state.value.toolsExpanded)
        model.toggleToolsBranch(); assertTrue(model.state.value.toolsExpanded)
        model.toggleToolsBranch(); assertFalse(model.state.value.toolsExpanded)
    }

    @Test fun localSlashCommandsClearCreateAndOpenTerminal() {
        val model = WorkspaceShellViewModel()
        model.submitMessage("old chat")
        assertTrue(model.executeLocalSlashCommand("/clear")); assertTrue(model.state.value.messages.isEmpty())
        val old = model.state.value.activeSessionId
        assertTrue(model.executeLocalSlashCommand("/new")); assertNotEquals(old, model.state.value.activeSessionId)
        assertTrue(model.executeLocalSlashCommand("/terminal")); assertEquals(WorkspaceMode.Terminal, model.state.value.mode)
        assertFalse(model.executeLocalSlashCommand("/unknown"))
    }

    @Test fun providerKeysAccordionKeepsOneRowExpanded() {
        var expanded: AiProvider? = null
        expanded = ProviderAccordionReducer.toggle(expanded, AiProvider.ANTHROPIC)
        assertEquals(AiProvider.ANTHROPIC, expanded)
        expanded = ProviderAccordionReducer.toggle(expanded, AiProvider.OPENAI)
        assertEquals(AiProvider.OPENAI, expanded)
        expanded = ProviderAccordionReducer.toggle(expanded, AiProvider.OPENAI)
        assertNull(expanded)
    }

    @Test fun themeTogglesPersistSynchronouslyWithoutLosingConcurrentUpdates() {
        val store = WorkspaceStateStore(temporaryFolder.newFolder("theme-race"))
        val model = WorkspaceShellViewModel(store = store)
        val workers = (0 until 31).map { Thread { model.toggleTheme() }.also { it.start() } }
        workers.forEach { it.join() }
        assertFalse(model.state.value.darkTheme)
        assertFalse(store.load().darkTheme)
    }

    @Test fun allDrawerDestinationsOpenAndDismiss() {
        val model = WorkspaceShellViewModel()
        listOf(WorkspaceDestination.PROJECTS, WorkspaceDestination.AI_TOOLS, WorkspaceDestination.GITHUB, WorkspaceDestination.LINUX).forEach { destination ->
            model.openDestination(destination)
            assertEquals(destination, model.state.value.destination)
            model.dismissDestination()
            assertNull(model.state.value.destination)
        }
    }

    private class RecordingTerminalSessionDisposer : TerminalSessionDisposer {
        val closed = mutableListOf<String>()
        var restartCalls = 0
        override fun closeSession(sessionId: String) { closed += sessionId }
        override fun restartAll() { restartCalls++ }
    }

    private class RecordingRuntimeController : RuntimeController {
        override val snapshot = MutableStateFlow(RuntimeSnapshot())
        val keepAwakeValues = mutableListOf<Boolean>(); val sessionCounts = mutableListOf<Int>()
        var startCalls = 0; var stopCalls = 0
        override fun connectIfRunning() = Unit
        override fun start() { startCalls++ }; override fun stop() { stopCalls++ }
        override fun setKeepAwake(enabled: Boolean) { keepAwakeValues += enabled }
        override fun updateSessionCount(count: Int) { sessionCounts += count }
    }

    private class RecordingLinuxEnvironment : LinuxEnvironmentControl {
        private val mutable = MutableStateFlow(LinuxEnvironmentState())
        override val state: StateFlow<LinuxEnvironmentState> = mutable
        var resetCalls = 0
        override fun select(distro: LinuxDistro) { mutable.value = mutable.value.copy(selectedDistro = distro) }
        override fun useBasicShell() { mutable.value = mutable.value.copy(useBasicShell = true) }
        override fun useInstalledLinux() { mutable.value = mutable.value.copy(useBasicShell = false, activeDistro = mutable.value.installedDistro) }
        override fun startInstall() { mutable.value = mutable.value.copy(progress = RootfsInstallProgress.FETCHING_MANIFEST) }
        override fun cancelInstall() { mutable.value = mutable.value.copy(progress = RootfsInstallProgress.IDLE) }
        override fun resetLinux() { resetCalls++; mutable.value = mutable.value.copy(installedDistro = null, activeDistro = null) }
        fun completeInstall(distro: LinuxDistro) { mutable.value = mutable.value.copy(installedDistro = distro, progress = RootfsInstallProgress.READY(distro)) }
    }
}
