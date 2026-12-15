package ai.kubedroid.feature.workspace

import ai.kubedroid.core.sandbox.TerminalTabKind
import ai.kubedroid.core.sandbox.awaitMcpSynced
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

/**
 * Spawn-gate contract: opencode/claude tabs wait for this boot's MCP
 * sync (stale `opencode.json` → `MCP server failed: kubedroid` on
 * device), but the gate must NEVER block kinds that don't read those
 * configs, and must return immediately while no endpoint is published
 * (fresh process, host not bound) — proven by the timeout below.
 */
class McpSpawnGateTest {

    @Test
    fun `gate never blocks shell and codex kinds`() = runBlocking {
        withTimeout(1_000) {
            awaitMcpSynced(TerminalTabKind.UBUNTU_SHELL)
            awaitMcpSynced(TerminalTabKind.CODEX)
        }
    }

    @Test
    fun `gate returns immediately when no endpoint is published`() = runBlocking {
        // Tests never start the MCP host: url/token are null, so even the
        // opencode path must fall through instead of waiting 15s.
        withTimeout(1_000) {
            awaitMcpSynced(TerminalTabKind.OPENCODE)
            awaitMcpSynced(TerminalTabKind.CLAUDE)
        }
    }
}
