package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.PersistedChatMessage
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceSession
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceState
import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.agent.WorkspaceStateStore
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
    fun submitsTrimmedLocalMessageAndIgnoresBlankInput() {
        val directory = temporaryFolder.newFolder("messages")
        val model = WorkspaceShellViewModel(store = WorkspaceStateStore(directory))
        assertFalse(model.submitMessage(" \n\t "))
        assertTrue(model.state.value.messages.isEmpty())
        assertTrue(model.submitMessage("  Hello workspace  "))
        assertEquals("Hello workspace", model.state.value.messages.single().text)
        assertEquals("Hello workspace", WorkspaceStateStore(directory).load().sessions.single().messages.single().text)
    }

    private class RecordingTerminalSessionDisposer : TerminalSessionDisposer {
        val closed = mutableListOf<String>()
        override fun closeSession(sessionId: String) { closed += sessionId }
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
