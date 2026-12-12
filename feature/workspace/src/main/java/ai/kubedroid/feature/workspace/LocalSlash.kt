package ai.kubedroid.feature.workspace

/** Local (non-agent) slash command actions the composer can trigger directly. */
enum class LocalSlashAction {
    OPEN_MODELS,
    CLEAR,
    COMPACT,
}

/**
 * Built-in slash commands executed by the app itself instead of being sent
 * to the agent. Typed submissions in the composer run through the exact
 * same dispatch as tapping the rows in the `/` sheet; prompt-based
 * commands (`/init`, custom `/<skill>`) fall through to the active agent.
 */
object LocalSlash {
    /** Exact-match (first line, trimmed) interception, or null to pass through. */
    fun intercept(text: String): LocalSlashAction? {
        val first = text.lineSequence().firstOrNull().orEmpty().trim()
        return when (first) {
            "/models" -> LocalSlashAction.OPEN_MODELS
            "/clear" -> LocalSlashAction.CLEAR
            "/compact" -> LocalSlashAction.COMPACT
            else -> null
        }
    }
}
