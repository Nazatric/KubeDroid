package ai.kubedroid.core.sandbox

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One raw-shell output line with a monotonic id (stable LazyColumn key). */
data class ShellLine(val id: Long, val text: String)

/**
 * Fixed-capacity ring buffer for raw shell output. Emits immutable list
 * snapshots; old lines are evicted so a long session cannot grow without
 * bound or stall recomposition.
 */
class ShellRing(private val capacity: Int = 500) {
    private val lines = ArrayDeque<ShellLine>(capacity)
    private var nextId = 0L
    private val _snapshot = MutableStateFlow<List<ShellLine>>(emptyList())

    val snapshot: StateFlow<List<ShellLine>> = _snapshot

    @Synchronized
    fun append(text: String) {
        val clipped = if (text.length > MAX_LINE) text.take(MAX_LINE) + "…" else text
        lines.addLast(ShellLine(nextId++, clipped))
        while (lines.size > capacity) lines.removeFirst()
        _snapshot.value = lines.toList()
    }

    @Synchronized
    fun clear() {
        lines.clear()
        _snapshot.value = emptyList()
    }

    @Synchronized
    fun size(): Int = lines.size

    companion object {
        private const val MAX_LINE = 2_000
    }
}
