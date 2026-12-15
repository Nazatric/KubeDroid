package ai.kubedroid.feature.workspace

import android.content.Context
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.core.sandbox.TerminalSessionStore
import ai.kubedroid.core.sandbox.TerminalTabKind
import ai.kubedroid.core.sandbox.TerminalTabs
import ai.kubedroid.core.sandbox.awaitMcpSynced
import ai.kubedroid.core.sandbox.openTabFlow
import ai.kubedroid.core.terminal.TerminalSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Shared tab operations for the workspace top bar, drawer and the
 * terminal body — one implementation of the openTabFlow ordering
 * (MCP gate, guest+Xvfb ensure, single-flight spawn) so every surface
 * opens tabs identically.
 */
internal class TabController(
    private val scope: CoroutineScope,
    private val context: Context,
) {
    val store: TerminalSessionStore get() = TerminalSessionStore.global

    fun open(kind: TerminalTabKind) {
        val id = store.addTab(kind)
        scope.launch {
            openTabFlow(
                store = store,
                id = id,
                kind = kind,
                ensureReady = { SandboxRuntime.ensureGuestSession() },
                mcpGate = { awaitMcpSynced(kind) },
                currentEngine = { SandboxRuntime.state.value.engine },
                spawn = { engine -> TerminalTabs.open(kind, engine, rows = 24, cols = 80) },
                onSpawnError = { attempt, failure ->
                    if (attempt >= 3) {
                        store.setError(id, failure.message ?: "spawn failed")
                    }
                },
            )
        }
    }

    fun close(id: Long) {
        val tab = store.closeTab(id) ?: return
        scope.launch { runCatching { tab.session?.close() } }
        if (store.tabs.value.isEmpty()) TerminalSessionService.stop(context)
    }
}
