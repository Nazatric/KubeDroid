package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.agent.WorkspaceSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WorkspaceMessage(val id: Long, val text: String)

data class WorkspaceShellState(
    val sessions: List<WorkspaceSession> = emptyList(),
    val activeSessionId: String? = null,
    val mode: WorkspaceMode = WorkspaceMode.Chat,
    val darkTheme: Boolean = true,
    val messages: List<WorkspaceMessage> = emptyList(),
)

/** Lightweight state holder; Phase 1 keeps all submitted messages local to this process. */
class WorkspaceShellViewModel {
    private val mutableState = MutableStateFlow(WorkspaceShellState())
    val state: StateFlow<WorkspaceShellState> = mutableState.asStateFlow()
    private var nextMessageId = 0L

    fun createSession(): WorkspaceSession {
        val session = WorkspaceSession.create()
        mutableState.value = mutableState.value.copy(
            sessions = mutableState.value.sessions + session,
            activeSessionId = session.id,
            messages = emptyList(),
        )
        return session
    }

    fun switchSession(sessionId: String) {
        if (mutableState.value.sessions.none { it.id == sessionId }) return
        mutableState.value = mutableState.value.copy(activeSessionId = sessionId, messages = emptyList())
    }

    fun switchMode(mode: WorkspaceMode) {
        mutableState.value = mutableState.value.copy(mode = mode)
    }

    fun toggleTheme() {
        mutableState.value = mutableState.value.copy(darkTheme = !mutableState.value.darkTheme)
    }

    fun submitMessage(input: String): Boolean {
        val message = input.trim()
        if (message.isEmpty()) return false
        if (mutableState.value.activeSessionId == null) createSession()
        mutableState.value = mutableState.value.copy(
            messages = mutableState.value.messages + WorkspaceMessage(nextMessageId++, message),
        )
        return true
    }
}
