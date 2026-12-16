package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device report bug 6b/6c gate — the Agents & CLIs actions must run
 * VISIBLY in real terminal tabs through the shared openTabFlow system:
 *  - Antigravity Install / Update runs the pinned upstream
 *    `curl -fsSL https://antigravity.google/cli/install.sh | bash`
 *    inside the tab (never a hidden ViewModel script);
 *  - OpenCode Update runs `opencode upgrade` in its own tab kind;
 *  - the MCP spawn gate covers every kind whose TUI reads the
 *    SharedBrainSync-managed config.
 */
class TerminalTabsGateTest {

    @Test
    fun `antigravity tab runs the pinned upstream installer visibly`() {
        val script = TerminalTabs.antigravityScript()
        assertTrue(
            "exact installer command missing",
            script.contains("curl -fsSL https://antigravity.google/cli/install.sh | bash"),
        )
        assertTrue("progress echo missing", script.contains("Installing / updating Antigravity CLI"))
        assertTrue("exec agy missing", script.contains("exec agy"))
        // It must be the tab argv itself — visible in the PTY.
        val argv = TerminalTabs.argvFor(TerminalTabKind.ANTIGRAVITY)
        assertEquals(listOf("sh", "-lc", script), argv)
    }

    @Test
    fun `opencode update tab runs the self-updater visibly then relaunches`() {
        val argv = TerminalTabs.argvFor(TerminalTabKind.OPENCODE_UPDATE)
        assertEquals("sh", argv[0])
        val body = argv[2]
        assertTrue("opencode upgrade missing", body.contains("opencode upgrade"))
        assertTrue("progress echo missing", body.contains("Updating OpenCode"))
        assertTrue("relaunch missing", body.contains("exec opencode"))
        // The plain launcher stays a bare exec (no surprise upgrades).
        assertEquals(
            listOf("sh", "-lc", "exec opencode"),
            TerminalTabs.argvFor(TerminalTabKind.OPENCODE),
        )
    }

    @Test
    fun `mcp gate covers exactly the config-reading kinds`() {
        assertTrue(TerminalTabKind.OPENCODE.readsAgentMcpConfig())
        assertTrue(TerminalTabKind.OPENCODE_UPDATE.readsAgentMcpConfig())
        assertTrue(TerminalTabKind.CLAUDE.readsAgentMcpConfig())
        assertFalse(TerminalTabKind.CODEX.readsAgentMcpConfig())
        assertFalse(TerminalTabKind.ANTIGRAVITY.readsAgentMcpConfig())
        assertFalse(TerminalTabKind.UBUNTU_SHELL.readsAgentMcpConfig())
    }
}
