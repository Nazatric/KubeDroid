package dev.nazatric.kubedroid.core.terminal

import java.util.concurrent.ConcurrentHashMap

/** Keeps every workspace tab attached to its own long-lived shell instance. */
class TerminalSessionRegistry<T>(
    private val create: (String) -> T,
    private val dispose: (T) -> Unit,
) : AutoCloseable {
    private val sessions = ConcurrentHashMap<String, T>()

    fun session(sessionId: String): T {
        require(sessionId.isNotBlank() && sessionId.length <= 128) { "Invalid terminal session" }
        return sessions.computeIfAbsent(sessionId) { create(it) }
    }

    fun closeSession(sessionId: String) {
        sessions.remove(sessionId)?.let(dispose)
    }

    fun snapshot(): Map<String, T> = sessions.toMap()

    fun closeAll() = sessions.keys.toList().forEach(::closeSession)

    override fun close() = closeAll()
}
