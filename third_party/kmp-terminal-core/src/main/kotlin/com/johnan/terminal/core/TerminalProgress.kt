package com.johnan.terminal.core

/**
 * Progress indicator states defined by OSC 9;4 (ConEmu / Ghostty / Windows Terminal / iTerm2).
 */
enum class TerminalProgressState {
    NORMAL,
    ERROR,
    INDETERMINATE,
    PAUSED,
}

/**
 * Active progress state reported by the running application via `OSC 9;4;<state>;<progress>`.
 */
data class TerminalProgress(
    val state: TerminalProgressState,
    val progress: Int? = null,
) {
    init {
        if (progress != null) {
            require(progress in 0..100) { "progress must be in 0..100: $progress" }
        }
    }
}
