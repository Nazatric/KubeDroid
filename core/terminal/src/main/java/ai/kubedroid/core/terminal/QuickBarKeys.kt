package ai.kubedroid.core.terminal

/**
 * Quick-bar key sequences for the OpenCode PC TUI (v2.5.x contract).
 *
 * Leader is `Ctrl+X` (`\x18`); sequences are exactly what the TUI's
 * keybinding table parses, so a pill is one `writeText` away. `Thinking`
 * relies on `session.toggle.thinking` being bound to `ctrl+x t` in
 * `~/.config/opencode/opencode.json` (default is `none`) — the Stage-3
 * config sync installs that binding.
 */
object QuickBarKeys {

    const val LEADER_CTRL_X: String = "\u0018"

    /** `<leader>m` — model picker (also bound to F2). */
    const val MODELS: String = LEADER_CTRL_X + "m"

    /** `<leader>l` — session list. */
    const val SESSIONS: String = LEADER_CTRL_X + "l"

    /** `<leader>n` — new session. */
    const val NEW_SESSION: String = LEADER_CTRL_X + "n"

    /** `<leader>c` — compact the session. */
    const val COMPACT: String = LEADER_CTRL_X + "c"

    /** `<leader>a` — cycle Build/Plan agent. */
    const val AGENT_CYCLE: String = LEADER_CTRL_X + "a"

    /** `<leader>t` — toggle thinking blocks (requires config binding). */
    const val THINKING: String = LEADER_CTRL_X + "t"

    /** `Ctrl+P` — command palette ("Commands" pill). */
    const val PALETTE: String = "\u0010"

    /** `Tab` — Build/Plan quick toggle. */
    const val TAB: String = "\t"

    /** `Shift+Tab` — cycle agents (OpenCode default). */
    const val SHIFT_TAB: String = "\u001b[Z"

    /** `Esc`. */
    const val ESC: String = "\u001b"

    /** `Ctrl+C`. */
    const val CTRL_C: String = "\u0003"

    /** `Enter` (`\r` — terminals use CR). */
    const val ENTER: String = "\r"

    /** Arrow keys — normal cursor mode. */
    val ARROW_UP: String = "\u001b[A"
    val ARROW_DOWN: String = "\u001b[B"
    val ARROW_RIGHT: String = "\u001b[C"
    val ARROW_LEFT: String = "\u001b[D"

    /** Arrow keys — application cursor mode (`DECCKM`, used by OpenCode). */
    val APP_ARROW_UP: String = "\u001bOA"
    val APP_ARROW_DOWN: String = "\u001bOB"
    val APP_ARROW_RIGHT: String = "\u001bOC"
    val APP_ARROW_LEFT: String = "\u001bOD"

    /**
     * Types a slash command into the TUI and submits it — the "Connect"
     * pill (`/connect` needs an interactive TTY, which the PTY provides).
     */
    fun slashCommand(command: String): String =
        if (command.startsWith("/")) command + ENTER else "/$command$ENTER"

    /** Picks the arrow encoding for the emulator's cursor-key mode. */
    fun arrow(direction: Char, applicationMode: Boolean): String? = when (direction) {
        'u' -> if (applicationMode) APP_ARROW_UP else ARROW_UP
        'd' -> if (applicationMode) APP_ARROW_DOWN else ARROW_DOWN
        'r' -> if (applicationMode) APP_ARROW_RIGHT else ARROW_RIGHT
        'l' -> if (applicationMode) APP_ARROW_LEFT else ARROW_LEFT
        else -> null
    }
}
