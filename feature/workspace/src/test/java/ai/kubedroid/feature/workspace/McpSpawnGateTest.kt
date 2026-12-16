package ai.kubedroid.feature.workspace

import ai.kubedroid.core.sandbox.McpGateException
import ai.kubedroid.core.sandbox.TerminalTabKind
import ai.kubedroid.core.sandbox.awaitMcpSynced
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Spawn-gate contract (device report bug 3: opencode launched with 0
 * MCP servers on every cold start): opencode/claude tabs strictly
 * await THIS boot's host bind + HTTP self-check + config write — a
 * missing endpoint now FAILS BOUNDED with [McpGateException] instead
 * of silently passing (the old early-return bug). Kinds that don't
 * read those configs must still never block.
 */
class McpSpawnGateTest {

    @Test
    fun `gate never blocks shell, codex and antigravity kinds`() = runBlocking {
        withTimeout(1_000) {
            awaitMcpSynced(TerminalTabKind.UBUNTU_SHELL)
            awaitMcpSynced(TerminalTabKind.CODEX)
            awaitMcpSynced(TerminalTabKind.ANTIGRAVITY)
        }
    }

    @Test
    fun `gate fails bounded when no endpoint is published — never passes silently`() = runBlocking {
        // Tests never start the MCP host: url/token stay null. The gate
        // must WAIT (bounded) and then throw — the old behavior returned
        // instantly and let opencode spawn without MCP.
        val started = System.currentTimeMillis()
        try {
            withTimeout(5_000) {
                awaitMcpSynced(TerminalTabKind.OPENCODE, timeoutMs = 300)
            }
            fail("must throw McpGateException instead of passing blind")
        } catch (gate: McpGateException) {
            assertTrue(gate.message!!.contains("not bound"))
        }
        assertTrue(System.currentTimeMillis() - started < 4_000)
    }
}
