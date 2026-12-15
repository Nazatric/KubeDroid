package ai.kubedroid.core.sandbox

import ai.kubedroid.core.terminal.TerminalSession
import kotlinx.coroutines.delay

/**
 * The tab-open pipeline, extracted from the composable so ordering is
 * testable (device bug 00:00–00:02: OpenCode spawned before the guest
 * session + Xvfb :1 existed, so the TUI booted with `No DISPLAY … set`
 * until the user manually hit Start Desktop).
 *
 * Ordering contract, pinned by `TabOpenFlowTest`:
 *  1. [mcpGate] — this boot's live MCP endpoint must be on disk before
 *     the TUI reads its config ONCE at startup.
 *  2. per attempt: [ensureReady] (guest session + Xvfb :1 + openbox)
 *     runs BEFORE any PTY spawn;
 *  3. engine wait, then the single-flight [TerminalSessionStore.ensureSession]
 *     spawn (errors retry with backoff; the UI shows a calm
 *     "Starting Ubuntu environment…" until a session lands).
 */
suspend fun openTabFlow(
    store: TerminalSessionStore,
    id: Long,
    kind: TerminalTabKind,
    ensureReady: suspend () -> Unit,
    mcpGate: suspend () -> Unit,
    currentEngine: () -> EngineChoice?,
    spawn: suspend (EngineChoice) -> TerminalSession,
    onSpawnError: (attempt: Int, failure: Exception) -> Unit,
    sleep: suspend (Long) -> Unit = { delay(it) },
    maxAttempts: Int = 120,
) {
    // Config on disk first (bounded; instant when warm, instant when no
    // endpoint is published) — never one wait per retry.
    mcpGate()
    var attempt = 0
    while (attempt < maxAttempts && store.tab(id) != null) {
        // Best-effort every attempt: cold boot brings the guest session
        // and the Xvfb :1 desktop up before the spawn below; a mid-run
        // failure just falls through to the spawn's fast-fail + retry.
        runCatching { ensureReady() }
        val engine = currentEngine()
        if (engine == null) {
            sleep(500)
            attempt++
            continue
        }
        val session = try {
            store.ensureSession(id) { spawn(engine) }
        } catch (failure: Exception) {
            onSpawnError(attempt, failure)
            null
        }
        if (session != null) return
        if (store.tab(id) == null) return
        sleep(500)
        attempt++
    }
}

/**
 * Blocks (bounded) until SharedBrainSync has written THIS boot's live
 * MCP endpoint into both agent configs. Called before spawning the
 * opencode/claude tabs; other kinds pass instantly. No endpoint yet ->
 * nothing to wait for. Lives next to [openTabFlow] so the settings
 * Agents page can launch visible install tabs through the same gate.
 */
suspend fun awaitMcpSynced(kind: TerminalTabKind, timeoutMs: Long = 15_000) {
    if (kind != TerminalTabKind.OPENCODE && kind != TerminalTabKind.CLAUDE) return
    val url = McpEndpoint.url ?: return
    val token = McpEndpoint.token ?: return
    ai.kubedroid.core.agentbridge.SharedBrainSync.awaitSynced("$url|$token", timeoutMs)
}
