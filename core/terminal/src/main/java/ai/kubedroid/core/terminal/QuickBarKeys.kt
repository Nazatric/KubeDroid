package ai.kubedroid.core.terminal

/**
 * Quick-bar key sequences for the OpenCode PC TUI (v2.5.1 contract).
 *
 * Leader is `Ctrl+X` (`\x18`); sequences are exactly what the TUI's
 * keybinding table parses, so a pill is one `writeText` away. Every
 * byte below is pinned against `packages/tui/src/config/keybind.ts`
 * @ v2.5.1 (device bug 00:21: `Thinking` sent `<leader>t`, which is
 * `terminal.toggle` — it opened OpenCode's integrated root shell instead
 * of cycling reasoning variants; `variant.cycle` is plain `ctrl+t`).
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

    /**
     * `Ctrl+T` (`\u0014`) — **`variant.cycle`: Cycle model variants**
     * (keybind.ts @ v2.5.1 line 180; keybinds.mdx "Models and agents"
     * table). NOT `<leader>t`: that is `terminal.toggle` (line 100) and
     * opened the integrated root shell on device (00:21–00:26).
     */
    const val THINKING: String = "\u0014"

    /** `<leader>t` — OpenCode `terminal.toggle` (NEVER the Thinking pill). */
    const val TERMINAL_TOGGLE: String = LEADER_CTRL_X + "t"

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

    /** Pause between the modal-guard Esc and the real sequence. */
    const val MODAL_GUARD_PAUSE_MS = 40L

    /**
     * Quick-bar pill dispatch (device bug 4: Connect typed a literal
     * `/connect` into the already-open modal's Search box):
     *
     *  1. the IME bridge buffer is ALWAYS cleared first (stale text
     *     must never flush after the injection), then
     *  2. guarded sequences (Connect / Models / Sessions — slash and
     *     leader chords alike) send [ESC], pause [MODAL_GUARD_PAUSE_MS]
     *     ms so the TUI can close any open modal, and only then write
     *     the real sequence — a modal can never receive the raw
     *     `/connect` text itself;
     *  3. unguarded sequences go straight through.
     */
    suspend fun dispatch(
        sequence: String,
        guard: Boolean,
        clearIme: () -> Unit,
        write: suspend (String) -> Unit,
        pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    ) {
        clearIme()
        if (!guard) {
            write(sequence)
            return
        }
        write(ESC)
        pause(MODAL_GUARD_PAUSE_MS)
        write(sequence)
    }

    /** Picks the arrow encoding for the emulator's cursor-key mode. */
    fun arrow(direction: Char, applicationMode: Boolean): String? = when (direction) {
        'u' -> if (applicationMode) APP_ARROW_UP else ARROW_UP
        'd' -> if (applicationMode) APP_ARROW_DOWN else ARROW_DOWN
        'r' -> if (applicationMode) APP_ARROW_RIGHT else ARROW_RIGHT
        'l' -> if (applicationMode) APP_ARROW_LEFT else ARROW_LEFT
        else -> null
    }
}
