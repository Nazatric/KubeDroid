package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceShellViewModelTest {
    @Test
    fun createsAndSwitchesSessions() {
        val model = WorkspaceShellViewModel()
        assertNull(model.state.value.activeSessionId)
        val first = model.createSession()
        val second = model.createSession()
        assertEquals(second.id, model.state.value.activeSessionId)
        assertEquals(2, model.state.value.sessions.size)
        model.switchSession(first.id)
        assertEquals(first.id, model.state.value.activeSessionId)
        assertNotEquals(first.id, second.id)
    }

    @Test
    fun switchesTabsAndTheme() {
        val model = WorkspaceShellViewModel()
        assertEquals(WorkspaceMode.Chat, model.state.value.mode)
        model.switchMode(WorkspaceMode.Terminal)
        assertEquals(WorkspaceMode.Terminal, model.state.value.mode)
        model.switchMode(WorkspaceMode.Screen)
        assertEquals(WorkspaceMode.Screen, model.state.value.mode)
        model.switchMode(WorkspaceMode.Chat)
        assertEquals(WorkspaceMode.Chat, model.state.value.mode)
        assertTrue(model.state.value.darkTheme)
        model.toggleTheme()
        assertFalse(model.state.value.darkTheme)
        model.toggleTheme()
        assertTrue(model.state.value.darkTheme)
    }

    @Test
    fun submitsTrimmedLocalMessageAndIgnoresBlankInput() {
        val model = WorkspaceShellViewModel()
        assertFalse(model.submitMessage(" \n\t "))
        assertTrue(model.state.value.messages.isEmpty())
        assertTrue(model.submitMessage("  Hello workspace  "))
        assertEquals("Hello workspace", model.state.value.messages.single().text)
        assertEquals(1, model.state.value.sessions.size)
        assertNotEquals(null, model.state.value.activeSessionId)
    }
}
