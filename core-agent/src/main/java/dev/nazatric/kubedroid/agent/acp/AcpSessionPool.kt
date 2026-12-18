package dev.nazatric.kubedroid.agent.acp

/** Owns a bounded set of independent ACP sessions; slots are not replaced implicitly. */
class AcpSessionPool<T : AutoCloseable>(private val maximumSessions: Int = 3) : AutoCloseable {
    private val sessions = linkedMapOf<String, T>()
    private var closed = false

    init { require(maximumSessions in 1..3) { "ACP sessions are limited to three" } }

    @Synchronized
    fun add(id: String, create: () -> T): T {
        require(!closed) { "ACP session pool is closed" }
        require(id.isNotBlank()) { "Session id is required" }
        require(id !in sessions) { "An ACP session already uses this id" }
        require(sessions.size < maximumSessions) { "Close a session before opening another" }
        return create().also { sessions[id] = it }
    }

    @Synchronized fun get(id: String): T? = sessions[id]
    @Synchronized fun ids(): List<String> = sessions.keys.toList()

    @Synchronized
    fun remove(id: String): Boolean = sessions.remove(id)?.let { runCatching { it.close() }; true } ?: false

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        sessions.values.forEach { runCatching { it.close() } }
        sessions.clear()
    }
}
