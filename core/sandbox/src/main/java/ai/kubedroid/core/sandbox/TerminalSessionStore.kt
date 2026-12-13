package ai.kubedroid.core.sandbox

import ai.kubedroid.core.terminal.TerminalSession
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** One live terminal tab as the UI observes it. */
data class TerminalTab(
    val id: Long,
    val kind: TerminalTabKind,
    val session: TerminalSession? = null,
    val error: String? = null,
)

/**
 * Process-scoped terminal tab registry (device bug 01:57–02:34).
 *
 * The tab list, active id and monotonic id counter used to live in
 * `remember { … }` inside `TerminalWorkspace` — navigating to Settings
 * disposed the composable, and coming back started from an empty list
 * with a fresh `SessionPtyBackend`, which re-spawned `term-1` while the
 * daemon still owned it (`pty already running: term-1`). This singleton
 * survives navigation/rotation: the canvas re-attaches to the exact
 * live [TerminalSession] instances, and [ensureSession] is single-flight
 * so a tab can never be spawned twice.
 */
class TerminalSessionStore {

    private val ids = java.util.concurrent.atomic.AtomicLong(0)
    private val _tabs = MutableStateFlow<List<TerminalTab>>(emptyList())
    val tabs: StateFlow<List<TerminalTab>> = _tabs

    private val _activeId = MutableStateFlow(-1L)
    val activeId: StateFlow<Long> = _activeId

    /** Tabs currently inside [ensureSession]'s spawn section. */
    private val spawning = ConcurrentHashMap.newKeySet<Long>()

    /** Appends a session-less tab, makes it active, returns its id. */
    fun addTab(kind: TerminalTabKind): Long {
        val id = ids.incrementAndGet()
        _tabs.update { it + TerminalTab(id = id, kind = kind) }
        _activeId.value = id
        return id
    }

    fun tab(id: Long): TerminalTab? = _tabs.value.firstOrNull { it.id == id }

    fun setActive(id: Long) {
        if (_tabs.value.any { it.id == id }) _activeId.value = id
    }

    /** Removes the tab; returns it so the caller can close its session. */
    fun closeTab(id: Long): TerminalTab? {
        var removed: TerminalTab? = null
        _tabs.update { list ->
            val existing = list.firstOrNull { it.id == id }
            if (existing == null) {
                list
            } else {
                removed = existing
                list.filterNot { it.id == id }
            }
        }
        spawning.remove(id)
        if (_activeId.value == id) {
            _activeId.value = _tabs.value.lastOrNull()?.id ?: -1L
        }
        return removed
    }

    /** Records a spawn failure for the tab (shown after retries exhaust). */
    fun setError(id: Long, message: String) {
        _tabs.update { list ->
            list.map { if (it.id == id) it.copy(error = message) else it }
        }
    }

    /**
     * Attaches [spawn]'s session to the tab exactly once: an existing
     * session is returned as-is (navigation re-attach), a concurrent
     * caller waits for the in-flight spawn, and only the first caller
     * ever reaches [spawn]. Spawn exceptions propagate to the caller —
     * the UI keeps its retry loop — and never mark the tab spawned.
     */
    suspend fun ensureSession(id: Long, spawn: suspend () -> TerminalSession): TerminalSession? {
        while (true) {
            val current = tab(id) ?: return null
            current.session?.let { return it }
            if (!spawning.add(id)) {
                delay(100)
                continue
            }
            try {
                val session = spawn()
                _tabs.update { list ->
                    list.map {
                        if (it.id == id) it.copy(session = session, error = null) else it
                    }
                }
                return session
            } finally {
                spawning.remove(id)
            }
        }
    }

    companion object {
        /** One registry for the whole process. */
        val global = TerminalSessionStore()
    }
}
