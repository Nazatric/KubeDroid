package dev.nazatric.kubedroid.app

import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.agent.WorkspaceSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class WorkspaceMessage(val id: String = UUID.randomUUID().toString(), val text: String)

data class WorkspaceShellState(
    val sessions: List<WorkspaceSession> = listOf(WorkspaceSession()),
    val activeSessionId: String = "",
    val messages: List<WorkspaceMessage> = emptyList(),
    val isDarkTheme: Boolean = true,
) {
    val activeSession: WorkspaceSession
        get() = sessions.first { it.id == activeSessionId }
}

class WorkspaceShellViewModel {
    private val initialSession = WorkspaceSession()
    private val mutableState = MutableStateFlow(
        WorkspaceShellState(sessions = listOf(initialSession), activeSessionId = initialSession.id),
    )
    val state: StateFlow<WorkspaceShellState> = mutableState.asStateFlow()

    fun createSession() {
        val session = WorkspaceSession()
        mutableState.value = mutableState.value.copy(
            sessions = mutableState.value.sessions + session,
            activeSessionId = session.id,
            messages = emptyList(),
        )
    }

    fun switchSession(sessionId: String) {
        val current = mutableState.value
        if (current.sessions.any { it.id == sessionId }) {
            mutableState.value = current.copy(activeSessionId = sessionId, messages = emptyList())
        }
    }

    fun switchMode(mode: WorkspaceMode) {
        val current = mutableState.value
        mutableState.value = current.copy(
            sessions = current.sessions.map { if (it.id == current.activeSessionId) it.copy(mode = mode) else it },
        )
    }

    fun toggleTheme() {
        mutableState.value = mutableState.value.copy(isDarkTheme = !mutableState.value.isDarkTheme)
    }

    fun submitMessage(text: String) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        mutableState.value = mutableState.value.copy(messages = mutableState.value.messages + WorkspaceMessage(text = cleanText))
    }
}
