package ai.kubedroid.core.sandbox

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Device report bug 3 gate — kubedroid MCP failed on EVERY OpenCode
 * launch (0 MCP servers + red `Failed !`, then instant connect on
 * retry). `openTab(OPENCODE)` must strictly await, BEFORE any spawn:
 *  1. the host binds and publishes a live endpoint (never an early
 *     return on a not-yet-bound host), and
 *  2. that exact URL answers HTTP 200, and
 *  3. SharedBrainSync wrote THAT exact live port + token into
 *     `opencode.json` for THIS process run.
 * A timeout surfaces as a tab error and NEVER spawns opencode blind.
 */
class McpBootGateTest {

    /** Virtual clock: sleep advances time, never the wall clock. */
    private class Clock {
        var now = 0L
    }

    private val newEndpoint = McpBootEndpoint("http://127.0.0.1:8790/mcp", "tok-new")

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
    fun `openTab never spawns until host answers 200 and config holds the new port`() = runBlocking {
        val clock = Clock()
        // Host binds late (300ms), answers 200 from 500ms; the config
        // write lands at 800ms — before that, opencode.json still holds
        // the PREVIOUS run's stale entry.
        var opencodeJson = "{\"mcp\":{\"servers\":{\"kubedroid\":{\"url\":\"http://127.0.0.1:8787/mcp\"}}}}"
        var hostAnswering = false
        var configWritten = false

        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.OPENCODE)
        val spawnTimes = mutableListOf<Long>()

        openTabFlow(
            store = store,
            id = id,
            kind = TerminalTabKind.OPENCODE,
            ensureReady = {},
            mcpGate = {
                awaitMcpBootGate(
                    timeoutMs = 5_000,
                    liveEndpoint = { if (clock.now >= 300) newEndpoint else null },
                    hostResponds = { ep ->
                        hostAnswering = clock.now >= 500 && ep.url == newEndpoint.url
                        hostAnswering
                    },
                    configWritten = { ep ->
                        if (clock.now >= 800) {
                            // THIS run's sync writes the live endpoint.
                            opencodeJson =
                                "{\"mcp\":{\"servers\":{\"kubedroid\":{\"url\":\"${ep.url}\",\"token\":\"${ep.token}\"}}}}"
                            configWritten = true
                        }
                        configWritten && opencodeJson.contains(ep.url)
                    },
                    pollMs = 50,
                    sleep = { ms -> clock.now += ms },
                    now = { clock.now },
                )
            },
            currentEngine = { EngineChoice.SHROOT },
            spawn = { _ ->
                spawnTimes += clock.now
                // The contract: at spawn time the host already answered
                // 200 AND the config holds THIS run's live port.
                assertTrue("host must answer before spawn", hostAnswering)
                assertTrue(
                    "opencode.json must hold the new live port before spawn",
                    opencodeJson.contains(newEndpoint.url),
                )
                ai.kubedroid.core.terminal.TerminalSession("gate", "OpenCode", NeverSpawnBackend())
            },
            onSpawnError = { _, _ -> },
            sleep = { ms -> clock.now += ms },
            maxAttempts = 1,
        )

        assertEquals("exactly one spawn, only after the full gate", 1, spawnTimes.size)
        assertTrue(
            "spawn at ${spawnTimes[0]}ms must be >= the800ms config write",
            spawnTimes[0] >= 800,
        )
        assertNotNull(store.tab(id)?.session)
    }

    @Test
    fun `gate timeout surfaces a tab error and never spawns`() = runBlocking {
        val clock = Clock()
        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.OPENCODE)
        var spawnCalls = 0

        openTabFlow(
            store = store,
            id = id,
            kind = TerminalTabKind.OPENCODE,
            ensureReady = {},
            mcpGate = {
                awaitMcpBootGate(
                    timeoutMs = 1_000,
                    liveEndpoint = { null }, // host never binds
                    hostResponds = { false },
                    configWritten = { false },
                    pollMs = 100,
                    sleep = { ms -> clock.now += ms },
                    now = { clock.now },
                )
            },
            currentEngine = { EngineChoice.SHROOT },
            spawn = { spawnCalls++; throw IOException("must not spawn") },
            onSpawnError = { _, _ -> },
            sleep = { ms -> clock.now += ms },
            maxAttempts = 5,
        )

        assertEquals("spawn must never run without MCP", 0, spawnCalls)
        val error = store.tab(id)?.error
        assertNotNull("the tab must surface the gate failure", error)
        assertTrue("error names the missing host, got: $error", error!!.contains("not bound"))
        assertNullSession(store, id)
    }

    private fun assertNullSession(store: TerminalSessionStore, id: Long) {
        assertEquals(null, store.tab(id)?.session)
    }

    @Test
    fun `cancellation during the gate propagates — never recorded as a tab error`() = runBlocking {
        val store = TerminalSessionStore()
        val id = store.addTab(TerminalTabKind.OPENCODE)
        val gateStarted = CompletableDeferred<Unit>()
        val job = launch {
            openTabFlow(
                store = store,
                id = id,
                kind = TerminalTabKind.OPENCODE,
                ensureReady = {},
                mcpGate = {
                    gateStarted.complete(Unit)
                    awaitCancellation()
                },
                currentEngine = { EngineChoice.SHROOT },
                spawn = { throw IllegalStateException("must not spawn") },
                onSpawnError = { _, _ -> },
                maxGateAttempts = 1,
            )
        }
        gateStarted.await()
        job.cancelAndJoin()
        assertTrue("cancellation must propagate out of the gate retry", job.isCancelled)
        assertNull(
            "a cancelled scope is not a gate failure — no tab error",
            store.tab(id)?.error,
        )
        assertNullSession(store, id)
    }

    @Test
    fun `tab open flows run on the process-wide scope — composition dispose never cancels them`() {
        // Workspace + Settings dispose their compositions (opening the
        // other screen); a composition-typed scope would cancel the
        // long cold-boot gate mid-flight and strand the tab forever.
        val root = repoRoot()
        val launcher = java.io.File(
            root,
            "core/sandbox/src/main/java/ai/kubedroid/core/sandbox/TabLauncher.kt",
        ).readText()
        assertTrue(launcher.contains("object TabOpenScope"))
        val workspace = java.io.File(
            root,
            "feature/workspace/src/main/java/ai/kubedroid/feature/workspace/WorkspaceScreen.kt",
        ).readText()
        assertTrue(
            "TabController must be built on the process-wide scope",
            workspace.contains("TabController(TabOpenScope.scope"),
        )
        val settings = java.io.File(
            root,
            "feature/settings/src/main/java/ai/kubedroid/feature/settings/SettingsScreen.kt",
        ).readText()
        assertTrue(
            "settings agent tabs must launch on the process-wide scope",
            settings.contains("TabOpenScope.scope.launch"),
        )
        assertTrue(
            "composition-typed agent scope must be gone",
            !settings.contains("agentTabScope"),
        )
    }

    private fun repoRoot(): java.io.File {
        var dir: java.io.File? =
            java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (java.io.File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("repo root (settings.gradle.kts) not found above ${System.getProperty("user.dir")}")
    }

    @Test
    fun `gate fails bounded when the endpoint never appears`() {
        val clock = Clock()
        val started = System.currentTimeMillis()
        try {
            runBlocking {
                awaitMcpBootGate(
                    timeoutMs = 300,
                    liveEndpoint = { null },
                    hostResponds = { false },
                    configWritten = { false },
                    pollMs = 50,
                    sleep = { ms -> clock.now += ms },
                    now = { clock.now },
                )
            }
            fail("must throw McpGateException")
        } catch (gate: McpGateException) {
            assertTrue(gate.message!!.contains("not bound"))
        }
        // The virtual clock bounds the wait — no wall-clock dependency.
        assertTrue(clock.now >= 300)
        assertTrue(System.currentTimeMillis() - started < 5_000)
    }

    @Test
    fun `stale config from a previous run never satisfies the gate`() = runBlocking {
        val clock = Clock()
        // Previous run's file has the OLD port; this run's host bound to
        // a NEW port and answers 200 — the gate must still wait.
        var opencodeJson = "{\"mcp\":{\"servers\":{\"kubedroid\":{\"url\":\"http://127.0.0.1:8787/mcp\"}}}}"
        var threw = false
        try {
            awaitMcpBootGate(
                timeoutMs = 500,
                liveEndpoint = { newEndpoint },
                hostResponds = { true },
                configWritten = { ep -> opencodeJson.contains(ep.url) },
                pollMs = 50,
                sleep = { ms -> clock.now += ms },
                now = { clock.now },
            )
        } catch (gate: McpGateException) {
            threw = true
            assertTrue(gate.message!!.contains("does not contain"))
        }
        assertTrue("timeout on stale config", threw)
        org.junit.Assert.assertFalse(
            "stale file never mutated",
            opencodeJson.contains(newEndpoint.url),
        )
    }
}
