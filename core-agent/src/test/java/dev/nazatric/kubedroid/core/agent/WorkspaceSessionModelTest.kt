package dev.nazatric.kubedroid.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkspaceSessionModelTest {
    @Test
    fun newSessionsHaveUniqueIdsAndDefaultContracts() {
        val first = WorkspaceSession()
        val second = WorkspaceSession()

        assertNotEquals(first.id, second.id)
        assertEquals("New session", first.title)
        assertEquals(WorkspaceMode.Chat, first.mode)
    }

    @Test
    fun blankIdentityAndTitleAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { WorkspaceSession(id = " ") }
        assertThrows(IllegalArgumentException::class.java) { WorkspaceSession(title = "\t") }
    }
}
