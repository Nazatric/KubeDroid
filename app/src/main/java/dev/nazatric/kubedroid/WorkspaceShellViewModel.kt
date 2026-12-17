package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.PersistedChatMessage
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceSession
import dev.nazatric.kubedroid.core.agent.PersistedWorkspaceState
import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.agent.WorkspaceSession
import dev.nazatric.kubedroid.core.agent.WorkspaceStateStore
import dev.nazatric.kubedroid.core.runtime.NoOpRuntimeController
import dev.nazatric.kubedroid.core.runtime.RuntimeController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WorkspaceMessage(val id: Long, val text: String)

data class WorkspaceShellState(
    val sessions: List<WorkspaceSession> = emptyList(),
    val activeSessionId: String? = null,
    val mode: WorkspaceMode = WorkspaceMode.Chat,
    val darkTheme: Boolean = true,
    val keepAwake: Boolean = false,
    val messages: List<WorkspaceMessage> = emptyList(),
)

/** Local workspace state is saved atomically; runtime actions are delegated to the service client. */
class WorkspaceShellViewModel(
    private val store: WorkspaceStateStore? = null,
    private val runtimeController: RuntimeController = NoOpRuntimeController(),
) {
    private val initial = store?.load() ?: PersistedWorkspaceState.defaultState()
    private val mutableState = MutableStateFlow(initial.toShellState())
    val state: StateFlow<WorkspaceShellState> = mutableState.asStateFlow()
    val runtimeSnapshot = runtimeController.snapshot
    private var nextMessageId = initial.sessions.flatMap { it.messages }.maxOfOrNull { it.id }?.plus(1L) ?: 0L

    init {
        runtimeController.setKeepAwake(initial.keepAwake)
        runtimeController.updateSessionCount(initial.sessions.size)
    }

    fun createSession(): WorkspaceSession {
        val current = mutableState.value
        val session = WorkspaceSession.create(title = "Session ${current.sessions.size + 1}")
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

    fun switchMode(mode: WorkspaceMode) {
        mutableState.value = mutableState.value.copy(mode = mode)
    }

    fun toggleTheme() {
        mutableState.value = mutableState.value.copy(darkTheme = !mutableState.value.darkTheme)
        persist()
    }

    fun setKeepAwake(enabled: Boolean) {
        mutableState.value = mutableState.value.copy(keepAwake = enabled)
        runtimeController.setKeepAwake(enabled)
        persist()
    }

    fun startRuntime() = runtimeController.start()
    fun stopRuntime() = runtimeController.stop()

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

    private fun persist() {
        val current = mutableState.value
        val activeId = current.activeSessionId ?: current.sessions.first().id
        val sessionsWithCurrentMessages = current.sessions.map { session ->
            val messages = if (session.id == activeId) {
                current.messages.map { PersistedChatMessage(it.id, it.text) }
            } else {
                loadMessagesFor(session.id).map { PersistedChatMessage(it.id, it.text) }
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
                ),
            )
        }
        runtimeController.updateSessionCount(current.sessions.size)
    }

    private fun loadMessagesFor(sessionId: String): List<WorkspaceMessage> =
        store?.load()?.sessions?.firstOrNull { it.id == sessionId }?.messages?.map { WorkspaceMessage(it.id, it.text) }
            ?: emptyList()

    private fun PersistedWorkspaceState.toShellState(): WorkspaceShellState {
        val safe = if (sessions.isEmpty()) PersistedWorkspaceState.defaultState() else this
        val active = safe.sessions.firstOrNull { it.id == safe.activeSessionId } ?: safe.sessions.first()
        return WorkspaceShellState(
            sessions = safe.sessions.map { WorkspaceSession(it.id, it.title) },
            activeSessionId = active.id,
            darkTheme = safe.darkTheme,
            keepAwake = safe.keepAwake,
            messages = active.messages.map { WorkspaceMessage(it.id, it.text) },
        )
    }
}
