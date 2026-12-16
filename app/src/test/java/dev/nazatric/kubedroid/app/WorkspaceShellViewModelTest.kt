package dev.nazatric.kubedroid.app

import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceShellViewModelTest {
    @Test
    fun createsAndSwitchesSessions() {
        val viewModel = WorkspaceShellViewModel()
        val firstId = viewModel.state.value.activeSessionId
        viewModel.createSession()
        val secondId = viewModel.state.value.activeSessionId

        assertNotEquals(firstId, secondId)
        assertEquals(2, viewModel.state.value.sessions.size)
        viewModel.switchSession(firstId)
        assertEquals(firstId, viewModel.state.value.activeSessionId)
    }

    @Test
    fun switchesModesAndTheme() {
        val viewModel = WorkspaceShellViewModel()
        listOf(WorkspaceMode.Chat, WorkspaceMode.Terminal, WorkspaceMode.Screen).forEach { mode ->
            viewModel.switchMode(mode)
            assertEquals(mode, viewModel.state.value.activeSession.mode)
        }
        assertTrue(viewModel.state.value.isDarkTheme)
        viewModel.toggleTheme()
        assertFalse(viewModel.state.value.isDarkTheme)
    }

    @Test
    fun submitsTrimmedMessagesAndIgnoresBlankInput() {
        val viewModel = WorkspaceShellViewModel()
        viewModel.submitMessage("  hello workspace  ")
        viewModel.submitMessage(" \n ")

        assertEquals(listOf("hello workspace"), viewModel.state.value.messages.map { it.text })
    }
}
