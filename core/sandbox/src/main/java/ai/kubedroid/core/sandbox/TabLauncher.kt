package ai.kubedroid.core.sandbox

import ai.kubedroid.core.agentbridge.SharedBrainSync
import ai.kubedroid.core.terminal.TerminalSession
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay

/**
 * The tab-open pipeline, extracted from the composable so ordering is
 * testable (device bug 00:00–00:02: OpenCode spawned before the guest
 * session + Xvfb :1 existed, so the TUI booted with `No DISPLAY … set`
 * until the user manually hit Start Desktop).
 *
 * Ordering contract, pinned by `TabOpenFlowTest` + `McpBootGateTest`:
 *  1. [mcpGate] — THIS boot's live MCP endpoint must be bound,
 *     answering HTTP 200, and written into `opencode.json` by
 *     SharedBrainSync BEFORE any spawn (device report bug 3: OpenCode
 *     launched with 0 MCP servers on every cold start);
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
    maxGateAttempts: Int = 3,
) {
    // Strict MCP gate first (report bug 3): the config write needs the
    // guest session, which a cold bootstrap may still be bringing up —
    // so the gate RETRIES (each attempt is itself a bounded wait) and
    // only after [maxGateAttempts] failures does the tab surface the
    // exact error. A spawn NEVER happens without the live endpoint.
    var gateAttempt = 0
    while (true) {
        try {
            mcpGate()
            break
        } catch (gate: CancellationException) {
            // A cancelled scope is not a gate failure: never record it
            // as a tab error and never burn retries on it.
            throw gate
        } catch (gate: Exception) {
            if (store.tab(id) == null) return
            gateAttempt++
            if (gateAttempt >= maxGateAttempts) {
                store.setError(id, gate.message ?: "MCP endpoint not ready")
                return
            }
            sleep(1_000)
        }
    }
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
 * Process-wide scope for tab-open flows. The pre-spawn gate can wait
 * tens of seconds on a cold boot; a composition-typed scope (settings
 * or workspace disposing mid-wait) would cancel the flow and strand
 * the tab at "Starting…" forever. Tab close is the cooperative cancel:
 * [openTabFlow] polls [TerminalSessionStore.tab] at every step and
 * never spawns for a tab that is gone.
 */
object TabOpenScope {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

/** Live loopback MCP endpoint pair the spawn gate waits for. */
data class McpBootEndpoint(val url: String, val token: String) {
    /** `url|token` — the exact key SharedBrainSync marks as synced. */
    val key: String get() = "$url|$token"
}

/** Gate failure: the tab must surface this instead of spawning blind. */
class McpGateException(message: String) : IOException(message)

/**
 * Fast local self-check (report bug 3): the host must answer HTTP 200
 * to an MCP `initialize` POST on the EXACT live loopback URL — a bare
 * TCP connect would pass while the listener is still half-open or
 * serving a previous port.
 */
object McpSelfCheck {
    private const val INITIALIZE_BODY =
        "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"," +
            "\"params\":{\"protocolVersion\":\"2025-03-26\"," +
            "\"capabilities\":{},\"clientInfo\":" +
            "{\"name\":\"kubedroid-spawn-gate\",\"version\":\"1\"}}}"

    fun responds200(endpoint: McpBootEndpoint, timeoutMs: Int = 800): Boolean = try {
        val conn = URL(endpoint.url).openConnection() as HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Accept", "application/json, text/event-stream")
        if (endpoint.token.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer ${endpoint.token}")
        }
        conn.outputStream.use { out ->
            out.write(INITIALIZE_BODY.toByteArray(Charsets.UTF_8))
        }
        val code = conn.responseCode
        conn.disconnect()
        code == 200
    } catch (_: Exception) {
        false
    }
}

/**
 * Strict pre-spawn MCP gate (device report bug 3). One deadline bounds
 * three phases, polled with [sleep]:
 *  1. the host binds and publishes a live endpoint (never satisfied by
 *     a missing/blank url+token — the old early-return bug);
 *  2. that EXACT url answers HTTP 200 ([hostResponds]);
 *  3. THIS process run's SharedBrainSync marker confirms the write of
 *     that exact url+token into `~/.config/opencode/opencode.json` —
 *     the marker is in-memory per process, so a previous run's file or
 *     a stale flag can never satisfy it.
 *
 * Throws [McpGateException] on timeout — the caller must surface the
 * error and never spawn opencode without MCP.
 */
suspend fun awaitMcpBootGate(
    timeoutMs: Long,
    liveEndpoint: suspend () -> McpBootEndpoint?,
    hostResponds: suspend (McpBootEndpoint) -> Boolean,
    configWritten: suspend (McpBootEndpoint) -> Boolean,
    pollMs: Long = 150,
    sleep: suspend (Long) -> Unit = { delay(it) },
    now: () -> Long = { System.currentTimeMillis() },
) {
    val deadline = now() + timeoutMs

    suspend fun <T : Any> waitFirst(what: String, fetch: suspend () -> T?): T {
        while (true) {
            val hit = fetch()
            if (hit != null) return hit
            if (now() >= deadline) {
                throw McpGateException("$what after ${timeoutMs}ms")
            }
            sleep(pollMs)
        }
    }

    suspend fun awaitTrue(what: String, check: suspend () -> Boolean) {
        while (!check()) {
            if (now() >= deadline) {
                throw McpGateException("$what after ${timeoutMs}ms")
            }
            sleep(pollMs)
        }
    }

    // 1 + 2: bound, then answered on the live port.
    val endpoint = waitFirst("MCP host not bound") { liveEndpoint() }
    awaitTrue("MCP host did not answer 200 on ${endpoint.url}") { hostResponds(endpoint) }
    // 3: this run's config write of that exact endpoint.
    awaitTrue("opencode.json does not contain ${endpoint.url} for this run") {
        configWritten(endpoint)
    }
}

/** Kinds whose TUI reads a SharedBrainSync-managed MCP config at startup. */
fun TerminalTabKind.readsAgentMcpConfig(): Boolean = when (this) {
    TerminalTabKind.OPENCODE,
    TerminalTabKind.OPENCODE_UPDATE,
    TerminalTabKind.CLAUDE -> true

    TerminalTabKind.CODEX,
    TerminalTabKind.UBUNTU_SHELL,
    TerminalTabKind.ANTIGRAVITY -> false
}

/**
 * Real wiring of [awaitMcpBootGate] for the tab-open pipeline: waits
 * for the embedded host to bind + answer on its live loopback port and
 * for THIS run's SharedBrainSync to write that exact endpoint into the
 * agent configs — then the TUI spawns with MCP present (device report
 * bug 3: 0 MCP servers + red `Failed !` on every cold launch).
 * Called before spawning opencode/claude tabs; other kinds pass
 * instantly. Lives next to [openTabFlow] so the settings Agents page
 * can launch visible install tabs through the same gate.
 */
suspend fun awaitMcpSynced(kind: TerminalTabKind, timeoutMs: Long = 15_000) {
    if (!kind.readsAgentMcpConfig()) return
    awaitMcpBootGate(
        timeoutMs = timeoutMs,
        liveEndpoint = {
            val url = McpEndpoint.url
            val token = McpEndpoint.token
            if (url.isNullOrBlank() || token.isNullOrBlank()) {
                null
            } else {
                McpBootEndpoint(url, token)
            }
        },
        hostResponds = { McpSelfCheck.responds200(it) },
        configWritten = { SharedBrainSync.syncedKey.value == it.key },
    )
}
