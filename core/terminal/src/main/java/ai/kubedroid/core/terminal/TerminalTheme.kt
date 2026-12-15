package ai.kubedroid.core.terminal

/**
 * Terminal color themes (Part 2, Appearance & Terminal): the canvas
 * default background/foreground only — per-cell ANSI colors from the
 * guest stay untouched. `oled` keeps the hardware-proven pure #000000.
 */
enum class TerminalTheme(
    val id: String,
    val defaultBg: Int,
    val defaultFg: Int,
) {
    /** Device-verified baseline: true black canvas, light grey text. */
    OLED("oled", 0xFF000000.toInt(), 0xFFE0E0E0.toInt()),

    /** OpenCode Dark — near-black IDE surface. */
    OPENCODE_DARK("opencode", 0xFF0D1117.toInt(), 0xFFE6EDF3.toInt()),

    /** Catppuccin Mocha (official): base #1E1E2E, text #CDD6F4. */
    CATPPUCCIN_MOCHA("catppuccin", 0xFF1E1E2E.toInt(), 0xFFCDD6F4.toInt());

    companion object {
        fun fromId(id: String): TerminalTheme =
            entries.firstOrNull { it.id == id } ?: OLED
    }
}
