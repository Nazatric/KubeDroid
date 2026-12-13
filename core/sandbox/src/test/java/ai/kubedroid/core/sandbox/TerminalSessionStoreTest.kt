package ai.kubedroid.core.sandbox

import ai.kubedroid.core.terminal.PtyBackend
import ai.kubedroid.core.terminal.PtyProcess
import ai.kubedroid.core.terminal.TerminalSession
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device bug 01:57–02:34 (`Tab failed: pty spawn term-1 failed: pty
 * already running: term-1`): tab state lived in a composable, so
 * navigating to Settings and back reset everything and re-spawned the
 * running PTY. These tests pin the process-scoped store contract:
 * re-attach without a second spawn, monotonic unique tab ids, and
 * process-wide unique daemon PTY names across backend instances.
 */
class TerminalSessionStoreTest {

    private class FakeBackend : PtyBackend {
        override suspend fun spawn(
            argv: Array<String>,
            cwd: String?,
            envp: Array<String>,
            rows: Int,
            cols: Int,
        ): PtyProcess = PtyProcess(pid = 42, masterFd = 7)

        override suspend fun resize(masterFd: Int, rows: Int, cols: Int): Boolean = true
        override suspend fun read(masterFd: Int, buffer: ByteArray): Int = -1
        override suspend fun write(masterFd: Int, buffer: ByteArray, offset: Int, count: Int): Int = count
        override suspend fun close(masterFd: Int): Unit = Unit
        override suspend fun waitFor(pid: Int): Int = 0
        override suspend fun signal(pid: Int, sig: Int): Unit = Unit
    }

    private fun session(id: String): TerminalSession =
        TerminalSession(id = id, label = "OPENCODE", backend = FakeBackend())

    @Test
    fun `navigating away and back re-attaches without a second spawn`() = runBlocking {
        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.OPENCODE)
        val spawns = AtomicInteger(0)

        // First entry: the tab spawns exactly once.
        val first = store.ensureSession(id) {
            spawns.incrementAndGet()
            session("term-1")
        }
        assertNotNull(first)
        assertEquals(1, spawns.get())

        // "Return from Settings": same store, same tab — re-attach must
        // NOT reach spawn again (the daemon still owns term-1).
        val reattached = store.ensureSession(id) {
            spawns.incrementAndGet()
            session("term-1-again")
        }
        assertNotNull(reattached)
        assertEquals(first, reattached)
        assertEquals("spawn ran twice on re-attach", 1, spawns.get())
    }

    @Test
    fun `plus-new tabs allocate unique monotonic ids`() {
        val store = TerminalSessionStore()
        val a = store.addTab(TerminalTabKind.OPENCODE)
        val b = store.addTab(TerminalTabKind.UBUNTU_SHELL)
        val c = store.addTab(TerminalTabKind.CODEX)
        assertEquals(1L, a)
        assertEquals(2L, b)
        assertEquals(3L, c)
        assertEquals(3, store.tabs.value.size)
        assertEquals(c, store.activeId.value)

        // Closing never rewinds the counter: the next tab is still fresh.
        store.closeTab(b)
        val d = store.addTab(TerminalTabKind.CLAUDE)
        assertTrue(d > c)
        assertEquals(3, store.tabs.value.size)
    }

    @Test
    fun `close removes the tab and reassigns the active id`() {
        val store = TerminalSessionStore()
        val a = store.addTab(TerminalTabKind.OPENCODE)
        val b = store.addTab(TerminalTabKind.CLAUDE)
        assertEquals(b, store.activeId.value)

        val removed = store.closeTab(b)
        assertNotNull(removed)
        assertEquals(a, store.activeId.value)
        assertNull(store.closeTab(b)) // idempotent
        assertEquals(1, store.tabs.value.size)
    }

    @Test
    fun `ensureSession on a closed tab returns null without spawning`() = runBlocking {
        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.CODEX)
        store.closeTab(id)
        val result = store.ensureSession(id) { error("must not spawn") }
        assertNull(result)
    }

    @Test
    fun `daemon pty names are unique across backend instances`() {
        // Each tab builds its own SessionPtyBackend; the name allocator
        // is process-wide so tab #2 can never collide with term-1.
        val names = (1..5).map { "term-${PtyNames.nextHandle()}" }
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.all { it.matches(Regex("term-\\d+")) })
        // Distinct backend instances allocate disjoint handles.
        val a = PtyNames.nextHandle()
        val b = PtyNames.nextHandle()
        assertTrue(a != b)
    }

    @Test
    fun `spawn failures propagate and keep the tab retryable`() = runBlocking {
        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.OPENCODE)
        val attempts = AtomicInteger(0)

        // Contract: spawn exceptions PROPAGATE (the workspace catch block
        // runs its retry loop) and the tab is never marked spawned.
        val thrown = runCatching {
            store.ensureSession(id) {
                attempts.incrementAndGet()
                throw IOExceptionish("pty spawn term-1 failed: pty already running: term-1")
            }
        }.exceptionOrNull()
        assertTrue(thrown is IOExceptionish)
        assertEquals(1, attempts.get())
        assertNull(store.tab(id)?.session)

        // The UI retry loop calls again — spawn is reachable once more.
        val ok = store.ensureSession(id) {
            attempts.incrementAndGet()
            session("term-9")
        }
        assertNotNull(ok)
        assertEquals(2, attempts.get())
        // Success clears any earlier failure state.
        assertNull(store.tab(id)?.error)
    }

    private class IOExceptionish(message: String) : Exception(message)
}
