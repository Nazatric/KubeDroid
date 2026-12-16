package dev.nazatric.kubedroid.core.agent

import java.util.UUID

enum class WorkspaceMode {
    Chat,
    Terminal,
    Screen,
}

data class WorkspaceSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New session",
    val mode: WorkspaceMode = WorkspaceMode.Chat,
) {
    init {
        require(id.isNotBlank()) { "Session id must not be blank." }
        require(title.isNotBlank()) { "Session title must not be blank." }
    }
}
