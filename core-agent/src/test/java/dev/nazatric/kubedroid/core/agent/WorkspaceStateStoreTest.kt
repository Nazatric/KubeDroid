package dev.nazatric.kubedroid.core.agent

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceStateStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun atomicallySavesAndReloadsSessionsMessagesAndPreferences() {
        val store = WorkspaceStateStore(temporaryFolder.root)
        val state = PersistedWorkspaceState(
            darkTheme = false,
            keepAwake = true,
            activeSessionId = "second",
            activeProjectName = "Demo project",
            phoneTools = PersistedPhoneToolsSettings(desktopControl = true, filter = "desktop.*"),
            sessions = listOf(
                PersistedWorkspaceSession("first", "Session 1", listOf(PersistedChatMessage(1L, "Earlier note"))),
                PersistedWorkspaceSession("second", "Session 2", listOf(PersistedChatMessage(2L, "Saved message"))),
            ),
        )
        store.save(state)

        assertTrue(File(temporaryFolder.root, WorkspaceStateStore.STATE_FILE_NAME).isFile)
        assertFalse(File(temporaryFolder.root, "${WorkspaceStateStore.STATE_FILE_NAME}.tmp").exists())
        assertEquals(state, store.load())
    }

    @Test
    fun missingAndCorruptedFilesRecoverToSessionOne() {
        val directory = temporaryFolder.newFolder("missing")
        val store = WorkspaceStateStore(directory)
        val defaultState = PersistedWorkspaceState.defaultState()
        assertEquals(defaultState, store.load())

        File(directory, WorkspaceStateStore.STATE_FILE_NAME).writeText("{ invalid json ")
        assertEquals(defaultState, store.load())
    }

    @Test
    fun invalidSessionSelectionIsNormalizedToARealSession() {
        val store = WorkspaceStateStore(temporaryFolder.root)
        store.save(
            PersistedWorkspaceState(
                activeSessionId = "missing",
                sessions = listOf(PersistedWorkspaceSession("only", "Only session")),
            ),
        )
        assertEquals("only", store.load().activeSessionId)
    }
}
