package dev.nazatric.kubedroid.core.agent

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import kotlinx.serialization.json.Json

@Serializable
data class PersistedPhoneToolsSettings(
    val enabled: Boolean = true,
    val alerts: Boolean = true,
    val workspaceFiles: Boolean = true,
    val deviceInfo: Boolean = true,
    val clipboard: Boolean = false,
    val desktopControl: Boolean = false,
    val filter: String = "",
)

@Serializable
data class PersistedChatMessage(
    val id: Long,
    val text: String,
    val role: String = "user",
    val agentName: String? = null,
    val modelName: String? = null,
    val thoughtText: String = "",
    val toolCalls: List<TimelineToolCall> = emptyList(),
    val planSteps: List<TimelinePlanStep> = emptyList(),
    val isStreaming: Boolean = false,
    val stopReason: String? = null,
)

@Serializable
data class PersistedWorkspaceSession(
    val id: String,
    val title: String,
    val messages: List<PersistedChatMessage> = emptyList(),
)

@Serializable
data class PersistedWorkspaceState(
    val darkTheme: Boolean = true,
    val keepAwake: Boolean = false,
    val activeSessionId: String = DEFAULT_SESSION_ID,
    val sessions: List<PersistedWorkspaceSession> = listOf(defaultSession()),
    val activeProjectName: String? = null,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val phoneTools: PersistedPhoneToolsSettings = PersistedPhoneToolsSettings(),
) {
    companion object {
        const val DEFAULT_SESSION_ID = "session-1"
        fun defaultSession() = PersistedWorkspaceSession(DEFAULT_SESSION_ID, "Session 1")
        fun defaultState() = PersistedWorkspaceState()
    }
}

/** JSON store that commits by fsyncing a sibling temp file and atomically replacing the target. */
class WorkspaceStateStore(private val filesDirectory: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val stateFile: File get() = File(filesDirectory, STATE_FILE_NAME)
    private val temporaryFile: File get() = File(filesDirectory, "$STATE_FILE_NAME.tmp")

    @Synchronized
    fun load(): PersistedWorkspaceState {
        if (!stateFile.isFile) return PersistedWorkspaceState.defaultState()
        return runCatching {
            normalize(json.decodeFromString<PersistedWorkspaceState>(stateFile.readText(Charsets.UTF_8)))
        }.getOrElse { PersistedWorkspaceState.defaultState() }
    }

    @Synchronized
    fun save(state: PersistedWorkspaceState) {
        require(filesDirectory.exists() || filesDirectory.mkdirs()) { "Could not create workspace storage." }
        val contents = json.encodeToString(PersistedWorkspaceState.serializer(), normalize(state))
        FileOutputStream(temporaryFile).use { stream ->
            stream.write(contents.toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        try {
            Files.move(temporaryFile.toPath(), stateFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(temporaryFile.toPath(), stateFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun normalize(value: PersistedWorkspaceState): PersistedWorkspaceState {
        val validSessions = value.sessions.filter { it.id.isNotBlank() && it.title.isNotBlank() }
        val sessions = if (validSessions.isEmpty()) listOf(PersistedWorkspaceState.defaultSession()) else validSessions
        val activeId = value.activeSessionId.takeIf { id -> sessions.any { it.id == id } } ?: sessions.first().id
        return value.copy(sessions = sessions, activeSessionId = activeId)
    }

    companion object { const val STATE_FILE_NAME = "workspace_state.json" }
}
