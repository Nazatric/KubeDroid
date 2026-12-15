package ai.kubedroid.feature.workspace

import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.terminal.TerminalSession
import ai.kubedroid.core.sandbox.TerminalSessionStore
import ai.kubedroid.core.sandbox.TerminalTabKind
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gate (auto-boot ordering, device bug 00:00–00:02): the guest session +
 * Xvfb :1 must come up BEFORE any PTY spawn, and the MCP config gate
 * runs before everything — OpenCode must never boot into
 * `No DISPLAY / WAYLAND_DISPLAY / XDG_CURRENT_DESKTOP set`.
 */
class TabOpenFlowTest {

    private fun flow(
        store: TerminalSessionStore,
        id: Long,
        events: MutableList<String>,
        engine: () -> EngineChoice?,
        ensureReady: suspend () -> Unit = { events += "ensure" },
        mcpGate: suspend () -> Unit = { events += "mcp" },
        spawn: suspend (EngineChoice) -> TerminalSession = { events += "spawn"; throw IOExceptionish() },
        maxAttempts: Int = 3,
        sleep: suspend (Long) -> Unit = {},
    ) = runBlocking {
        openTabFlow(
            store = store,
            id = id,
            kind = TerminalTabKind.OPENCODE,
            ensureReady = ensureReady,
            mcpGate = mcpGate,
            currentEngine = engine,
            spawn = spawn,
            onSpawnError = { _, _ -> events += "error" },
            sleep = sleep,
            maxAttempts = maxAttempts,
        )
    }

    private class IOExceptionish : Exception("sandbox session not running")

    @Test
    fun `mcp gate then ensure then spawn — spawn never runs first`() {
        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.OPENCODE)
        val events = mutableListOf<String>()
        flow(
            store = store,
            id = id,
            events = events,
            engine = { EngineChoice.SHROOT },
            ensureReady = { events += "ensure" },
            mcpGate = { events += "mcp" },
            spawn = { events += "spawn"; throw IOExceptionish() },
            maxAttempts = 2,
        )
        // mcp once, then ensure BEFORE every spawn attempt.
        assertEquals(listOf("mcp", "ensure", "spawn", "error", "ensure", "spawn", "error"), events)
        // The tab was never marked spawned and the loop gave up cleanly.
        assertNull(store.tab(id)?.session)
    }

    @Test
    fun `engine not ready yet — wait without spawning, then spawn after ensure`() {
        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.OPENCODE)
        val events = mutableListOf<String>()
        var probes = 0
        flow(
            store = store,
            id = id,
            events = events,
            engine = {
                probes++
                if (probes < 3) null else EngineChoice.SHROOT
            },
            ensureReady = { events += "ensure" },
            mcpGate = { events += "mcp" },
            spawn = { events += "spawn"; TerminalSession("ok", "OpenCode", NeverSpawnBackend()) },
            maxAttempts = 5,
        )
        // No spawn before the engine landed, ensure ran on every attempt
        // (including the waiting ones), and the FIRST spawn wins — the
        // flow returns instead of retrying a success.
        assertEquals(listOf("mcp", "ensure", "ensure", "ensure", "spawn"), events)
        assertNotNull(store.tab(id)?.session)
    }

    /** Never invoked: the flow stores the session without starting it. */
    private class NeverSpawnBackend : ai.kubedroid.core.terminal.PtyBackend {
        override suspend fun spawn(
            argv: Array<String>,
            cwd: String?,
            envp: Array<String>,
            rows: Int,
            cols: Int,
        ): ai.kubedroid.core.terminal.PtyProcess = throw IllegalStateException("never")

        override suspend fun resize(masterFd: Int, rows: Int, cols: Int): Boolean = false

        override suspend fun read(masterFd: Int, buffer: ByteArray): Int = -1

        override suspend fun write(masterFd: Int, buffer: ByteArray, offset: Int, count: Int): Int = 0

        override suspend fun close(masterFd: Int) = Unit

        override suspend fun waitFor(pid: Int): Int = 0

        override suspend fun signal(pid: Int, sig: Int) = Unit
    }

    @Test
    fun `closed tab aborts the flow without further spawns`() {
        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.OPENCODE)
        val events = mutableListOf<String>()
        val attempts = AtomicInteger(0)
        flow(
            store = store,
            id = id,
            events = events,
            engine = { EngineChoice.SHROOT },
            ensureReady = { events += "ensure" },
            mcpGate = { events += "mcp" },
            spawn = {
                events += "spawn"
                attempts.incrementAndGet()
                if (attempts.get() == 1) store.closeTab(id)
                throw IOExceptionish()
            },
            maxAttempts = 10,
        )
        assertEquals(1, attempts.get())
        assertTrue(events.indexOf("spawn") < events.indexOf("error"))
        assertNull(store.tab(id))
    }
}
