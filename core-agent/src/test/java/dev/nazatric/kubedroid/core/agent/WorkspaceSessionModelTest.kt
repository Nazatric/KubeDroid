package dev.nazatric.kubedroid.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceSessionModelTest {
    @Test
    fun createdSessionHasUniqueIdAndReadableDefaultTitle() {
        val first = WorkspaceSession.create()
        val second = WorkspaceSession.create()
        assertTrue(first.id.isNotBlank())
        assertEquals("New session", first.title)
        assertNotEquals(first.id, second.id)
    }

    @Test
    fun defaultModeContractIsChat() {
        assertEquals(WorkspaceMode.Chat, WorkspaceMode.entries.first())
        assertEquals(listOf(WorkspaceMode.Chat, WorkspaceMode.Terminal, WorkspaceMode.Screen), WorkspaceMode.entries)
    }
}
