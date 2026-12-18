package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.PersistedChatMessage
import dev.nazatric.kubedroid.core.agent.AiProvider
import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import dev.nazatric.kubedroid.agent.acp.AcpModelInfo
import dev.nazatric.kubedroid.agent.acp.AcpPermissionOption
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceSession
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceState
import dev.nazatric.kubedroid.core.agent.WorkspaceStateStore
import dev.nazatric.kubedroid.core.runtime.LinuxDistro
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentControl
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentState
import dev.nazatric.kubedroid.core.runtime.RootfsInstallProgress
import dev.nazatric.kubedroid.core.runtime.RuntimeController
import dev.nazatric.kubedroid.core.runtime.RuntimeSnapshot
import dev.nazatric.kubedroid.core.terminal.TerminalSessionDisposer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceShellViewModelTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun startsWithVisibleDefaultSessionAndCreatesAndSwitchesSessions() {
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

    @Test
    fun restoresSessionsMessagesThemeAndKeepAwakeFromStore() {
        val directory = temporaryFolder.newFolder("restore")
        WorkspaceStateStore(directory).save(
            PersistedWorkspaceState(
                darkTheme = false,
                keepAwake = true,
                activeSessionId = "saved-session",
                sessions = listOf(
                    PersistedWorkspaceSession("saved-session", "Saved", listOf(PersistedChatMessage(8L, "Saved line"))),
                ),
            ),
        )
        val model = WorkspaceShellViewModel(store = WorkspaceStateStore(directory))
        assertEquals("saved-session", model.state.value.activeSessionId)
        assertEquals("Saved", model.state.value.sessions.single().title)
        assertEquals("Saved line", model.state.value.messages.single().text)
        assertFalse(model.state.value.darkTheme)
        assertTrue(model.state.value.keepAwake)
    }

    @Test
    fun persistsActiveProjectAcrossModelRestart() {
        val directory = temporaryFolder.newFolder("active-project")
        val store = WorkspaceStateStore(directory)
        val first = WorkspaceShellViewModel(store = store)
        first.setActiveProject("demo")
        assertEquals("demo", WorkspaceShellViewModel(store = store).state.value.activeProjectName)
    }

    @Test
    fun persistsMcpServerConfigurationAcrossModelRestart() {
        val store = WorkspaceStateStore(temporaryFolder.newFolder("mcp-config"))
        val model = WorkspaceShellViewModel(store = store)
        val config = McpServerConfig("local-tools", command = "mcp-local", args = listOf("--stdio"))
        model.setMcpServers(listOf(config))
        assertEquals(listOf(config), WorkspaceShellViewModel(store = store).state.value.mcpServers)
    }

    @Test
    fun deletingSessionsKeepsFallbackAndClosesTerminal() {
        val terminalSessions = RecordingTerminalSessionDisposer()
        val model = WorkspaceShellViewModel(terminalSessions = terminalSessions)
        val first = model.state.value.sessions.single()
        val second = model.createSession()
        val third = model.createSession()

        assertTrue(model.deleteSession(third.id))
        assertEquals(listOf(first.id, second.id), model.state.value.sessions.map { it.id })
        assertEquals(second.id, model.state.value.activeSessionId)
        assertEquals(listOf(third.id), terminalSessions.closed)

        assertTrue(model.deleteSession(first.id))
        assertEquals(listOf(second.id), model.state.value.sessions.map { it.id })
        assertEquals(second.id, model.state.value.activeSessionId)
        assertEquals(listOf(third.id, first.id), terminalSessions.closed)
    }

    @Test
    fun deletingSoleSessionIsIgnored() {
        val terminalSessions = RecordingTerminalSessionDisposer()
        val model = WorkspaceShellViewModel(terminalSessions = terminalSessions)
        val sole = model.state.value.sessions.single()

        assertFalse(model.deleteSession(sole.id))
        assertEquals(listOf(sole), model.state.value.sessions)
        assertEquals(sole.id, model.state.value.activeSessionId)
        assertTrue(terminalSessions.closed.isEmpty())
    }

    @Test
    fun linuxSetupSelectsDistroFallsBackAndResetKeepsWorkspaceSessions() {
        val linux = RecordingLinuxEnvironment()
        val model = WorkspaceShellViewModel(linuxEnvironment = linux)
        val sessionsBefore = model.state.value.sessions

        assertEquals(LinuxDistro.UBUNTU, model.linuxState.value.selectedDistro)
        assertEquals(null, model.linuxState.value.installedDistro)
        model.selectLinuxDistro(LinuxDistro.ALPINE)
        model.startLinuxInstall()
        assertEquals(LinuxDistro.ALPINE, model.linuxState.value.selectedDistro)
        assertEquals(RootfsInstallProgress.FETCHING_MANIFEST, model.linuxState.value.progress)

        linux.completeInstall(LinuxDistro.ALPINE)
        assertEquals(LinuxDistro.ALPINE, model.linuxState.value.installedDistro)
        model.useBasicShell()
        assertTrue(model.linuxState.value.useBasicShell)
        model.resetLinux()

        assertEquals(null, model.linuxState.value.installedDistro)
        assertEquals(sessionsBefore, model.state.value.sessions)
        assertEquals(1, linux.resetCalls)
    }

    @Test
    fun switchingTabsKeepsOneModeValueInSync() {
        val model = WorkspaceShellViewModel()
        assertEquals(WorkspaceMode.Chat, model.state.value.mode)
        listOf(WorkspaceMode.Terminal, WorkspaceMode.Screen, WorkspaceMode.Chat).forEach { mode ->
            model.switchMode(mode)
            assertEquals(mode, model.state.value.mode)
        }
    }

    @Test
    fun themeKeepAwakeAndRuntimeActionsPersistAndDelegate() {
        val runtime = RecordingRuntimeController()
        val directory = temporaryFolder.newFolder("delegation")
        val store = WorkspaceStateStore(directory)
        val model = WorkspaceShellViewModel(store = store, runtimeController = runtime)
        model.toggleTheme()
        model.setKeepAwake(true)
        model.startRuntime()
        model.stopRuntime()

        assertTrue(runtime.keepAwakeValues.last())
        assertEquals(1, runtime.startCalls)
        assertEquals(1, runtime.stopCalls)
        val reloaded = store.load()
        assertFalse(reloaded.darkTheme)
        assertTrue(reloaded.keepAwake)
        assertEquals(1, runtime.sessionCounts.last())
    }

    @Test
    fun themeTogglesPersistSynchronouslyWithoutLosingConcurrentUpdates() {
        val directory = temporaryFolder.newFolder("theme-race")
        val store = WorkspaceStateStore(directory)
        val model = WorkspaceShellViewModel(store = store)
        val workers = (0 until 31).map { Thread { model.toggleTheme() }.also { worker -> worker.start() } }
        workers.forEach { worker -> worker.join() }
        assertFalse(model.state.value.darkTheme)
        assertFalse(store.load().darkTheme)
        assertFalse(WorkspaceShellViewModel(store = store).state.value.darkTheme)
    }

    @Test
    fun submitsTrimmedLocalMessageAndIgnoresBlankInput() {
        val directory = temporaryFolder.newFolder("messages")
        val model = WorkspaceShellViewModel(store = WorkspaceStateStore(directory))
        assertFalse(model.submitMessage(" \n\t "))
        assertTrue(model.state.value.messages.isEmpty())
        assertTrue(model.submitMessage("  Hello workspace  "))
        assertEquals("Hello workspace", model.state.value.messages.single().text)
        assertEquals("Hello workspace", WorkspaceStateStore(directory).load().sessions.single().messages.single().text)
    }

    @Test
    fun drawerToolsBranchStartsCollapsedAndToggles() {
        val model = WorkspaceShellViewModel()
        assertFalse(model.state.value.toolsExpanded)
        model.toggleToolsBranch()
        assertTrue(model.state.value.toolsExpanded)
        model.toggleToolsBranch()
        assertFalse(model.state.value.toolsExpanded)
    }

    @Test
    fun allDrawerDestinationsOpenWithoutDependingOnDrawerAnimation() {
        val model = WorkspaceShellViewModel()
        val destinations = listOf(
            WorkspaceDestination.PROJECTS,
            WorkspaceDestination.AI_TOOLS,
            WorkspaceDestination.GITHUB,
            WorkspaceDestination.LINUX,
        )
        destinations.forEach { destination ->
            model.openDestination(destination)
            assertEquals(destination, model.state.value.destination)
            model.dismissDestination()
            assertEquals(null, model.state.value.destination)
        }
    }

    @Test
    fun providerKeysAccordionKeepsAtMostOneRowExpanded() {
        var expanded: AiProvider? = null
        expanded = ProviderAccordionReducer.toggle(expanded, AiProvider.ANTHROPIC)
        assertEquals(AiProvider.ANTHROPIC, expanded)
        expanded = ProviderAccordionReducer.toggle(expanded, AiProvider.OPENAI)
        assertEquals(AiProvider.OPENAI, expanded)
        expanded = ProviderAccordionReducer.toggle(expanded, AiProvider.OPENAI)
        assertEquals(null, expanded)
    }

    @Test
    fun localSlashCommandsClearCreateAndOpenTerminal() {
        val model = WorkspaceShellViewModel()
        model.submitMessage("old chat")
        assertTrue(model.executeLocalSlashCommand("/clear"))
        assertTrue(model.state.value.messages.isEmpty())
        val oldSession = model.state.value.activeSessionId
        assertTrue(model.executeLocalSlashCommand("/new"))
        assertNotEquals(oldSession, model.state.value.activeSessionId)
        assertTrue(model.executeLocalSlashCommand("/terminal"))
        assertEquals(WorkspaceMode.Terminal, model.state.value.mode)
        assertFalse(model.executeLocalSlashCommand("/unknown"))
    }

    @Test
    fun modelAndPermissionStateUpdatesAreActionable() {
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
        assertEquals(null, permissionOptionForAction(listOf("deny" to "Deny"), allowAlways = false))
        assertEquals(null, permissionState.copy(permission = null).permission)
    }

    private class RecordingTerminalSessionDisposer : TerminalSessionDisposer {
        val closed = mutableListOf<String>()
        override fun closeSession(sessionId: String) { closed += sessionId }
    }

    private class RecordingLinuxEnvironment : LinuxEnvironmentControl {
        private val mutable = MutableStateFlow(LinuxEnvironmentState())
        override val state: StateFlow<LinuxEnvironmentState> = mutable
        var resetCalls = 0
        override fun select(distro: LinuxDistro) { mutable.value = mutable.value.copy(selectedDistro = distro) }
        override fun useBasicShell() { mutable.value = mutable.value.copy(useBasicShell = true) }
        override fun useInstalledLinux() { mutable.value = mutable.value.copy(useBasicShell = false) }
        override fun startInstall() { mutable.value = mutable.value.copy(progress = RootfsInstallProgress.FETCHING_MANIFEST) }
        override fun cancelInstall() { mutable.value = mutable.value.copy(progress = RootfsInstallProgress.IDLE) }
        override fun resetLinux() {
            resetCalls++
            mutable.value = mutable.value.copy(installedDistro = null, useBasicShell = false, progress = RootfsInstallProgress.IDLE)
        }
        fun completeInstall(distro: LinuxDistro) {
            mutable.value = mutable.value.copy(installedDistro = distro, progress = RootfsInstallProgress.READY(distro))
        }
    }

    private class RecordingRuntimeController : RuntimeController {
        private val mutable = MutableStateFlow(RuntimeSnapshot())
        override val snapshot: StateFlow<RuntimeSnapshot> = mutable
        val keepAwakeValues = mutableListOf<Boolean>()
        val sessionCounts = mutableListOf<Int>()
        var startCalls = 0
        var stopCalls = 0
        override fun connectIfRunning() = Unit
        override fun start() { startCalls++ }
        override fun stop() { stopCalls++ }
        override fun setKeepAwake(enabled: Boolean) { keepAwakeValues += enabled }
        override fun updateSessionCount(count: Int) { sessionCounts += count }
    }
}
