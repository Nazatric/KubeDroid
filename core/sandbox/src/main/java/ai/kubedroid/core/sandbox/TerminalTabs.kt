package ai.kubedroid.core.sandbox

import ai.kubedroid.core.terminal.TerminalSession
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/** Kinds of terminal tab the quick-add menu can open. */
enum class TerminalTabKind { OPENCODE, CLAUDE, CODEX, UBUNTU_SHELL }

/**
 * Opens terminal tabs inside the ONE guest session (M6 lease: no second
 * engine exec — tabs ride the session's `pty_*` channel so each child
 * gets a real controlling terminal).
 *
 * The spawn fails fast with [IOException] when the sandbox session is not
 * up yet; the UI retries until bootstrap finishes.
 */
object TerminalTabs {

    private val counter = AtomicLong(1)

    private val baseEnv = mapOf(
        "PATH" to SandboxCommand.GUEST_PATH,
        "HOME" to "/root",
        "LANG" to "C.UTF-8",
    )

    /**
     * Env for every spawned PTY. `DISPLAY`/`XDG_CURRENT_DESKTOP` ride
     * along so OpenCode and every agent see the live X11 desktop the
     * moment they start (device bug 00:00: `No DISPLAY / WAYLAND_DISPLAY
     * / XDG_CURRENT_DESKTOP set` on a cold boot). Internal so the gate
     * test can pin the contract.
     */
    internal val ttyEnv = baseEnv + mapOf(
        "TERM" to "xterm-256color",
        "COLORTERM" to "truecolor",
        "DISPLAY" to ":1",
        "XDG_CURRENT_DESKTOP" to "Openbox",
    )

    /** Guest cwd: the mounted project folder when present, else /root. */
    private fun cwd(): String =
        if (SandboxRuntime.workspaceBind != null) "/workspace/project" else ""

    /**
     * Spawns the tab's process on a fresh PTY sized [rows] x [cols].
     * The caller resizes immediately from the first measured layout.
     */
    suspend fun open(kind: TerminalTabKind, engine: EngineChoice, rows: Int, cols: Int): TerminalSession {
        val guest = GuestSession.activeFor(engine)
            ?: throw IOException("sandbox session not running")
        val session = TerminalSession(
            id = "tab-${counter.getAndIncrement()}",
            label = kind.name,
            backend = SessionPtyBackend(guest),
        )
        session.start(
            argv = argvFor(kind),
            cwd = cwd(),
            env = ttyEnv,
            rows = rows,
            cols = cols,
        )
        return session
    }

    private fun argvFor(kind: TerminalTabKind): List<String> = when (kind) {
        TerminalTabKind.UBUNTU_SHELL -> listOf("sh", "-l")

        // Free no-login models are on by default; the TUI owns /connect.
        TerminalTabKind.OPENCODE -> listOf("sh", "-lc", "exec opencode")

        // First tap = live install in the tab itself (curl + sha256
        // verify, then exec). Reinstall-free on later taps.
        TerminalTabKind.CLAUDE -> listOf("sh", "-lc", claudeScript())

        TerminalTabKind.CODEX -> listOf(
            "sh", "-lc",
            "command -v codex >/dev/null 2>&1 || " +
                "{ echo \"Installing Codex CLI (first run)...\"; npm install -g @openai/codex; }; " +
                "exec codex",
        )
    }

    private fun claudeScript(): String {
        val asset = SandboxAssets.CLAUDE_ASSET
        val version = SandboxAssets.CLAUDE_CODE_VERSION
        return listOf(
            "if command -v claude >/dev/null 2>&1; then exec claude; fi",
            "echo \"Installing Claude Code $version (first run)...\"",
            "curl -fsSL --max-time 300 ${asset.url} -o /tmp/claude.pinned",
            "echo \"${asset.sha256}  /tmp/claude.pinned\" | sha256sum -c -",
            "cp /tmp/claude.pinned /usr/local/bin/claude && chmod 755 /usr/local/bin/claude",
            "exec claude",
        ).joinToString("\n")
    }
}
