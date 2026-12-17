package dev.nazatric.kubedroid.core.agent

import java.util.UUID

enum class WorkspaceMode { Chat, Terminal, Screen }

data class WorkspaceSession(
    val id: String,
    val title: String,
) {
    init {
        require(id.isNotBlank()) { "A session needs an id." }
        require(title.isNotBlank()) { "A session needs a title." }
    }

    companion object {
        fun create(title: String = "New session"): WorkspaceSession =
            WorkspaceSession(id = UUID.randomUUID().toString(), title = title)
    }
}
