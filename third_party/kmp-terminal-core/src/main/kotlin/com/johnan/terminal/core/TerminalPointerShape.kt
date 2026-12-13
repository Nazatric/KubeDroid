package com.johnan.terminal.core

/**
 * Mouse pointer shapes controllable via `OSC 22;<cursor_name>`.
 */
enum class TerminalPointerShape {
    DEFAULT,
    TEXT,
    HAND,
    CROSSHAIR,
    WAIT,
    HELP,
    MOVE,
    NOT_ALLOWED,
    RESIZE_EW,
    RESIZE_NS,
    NONE,
    ;

    companion object {
        /**
         * Parses a CSS3 / X11 cursor name or comma-separated fallback list into a [TerminalPointerShape],
         * returning `null` if no candidate is recognized.
         */
        fun parse(raw: String): TerminalPointerShape? {
            val candidates = raw.split(',')
            for (candidate in candidates) {
                val mapped = when (candidate.trim().lowercase()) {
                    "default", "left_ptr", "arrow", "auto" -> DEFAULT
                    "text", "xterm", "ibeam", "vertical-text" -> TEXT
                    "pointer", "hand", "hand1", "hand2" -> HAND
                    "crosshair", "cross", "tcross" -> CROSSHAIR
                    "wait", "watch", "progress" -> WAIT
                    "help", "question_arrow" -> HELP
                    "move", "fleur", "all-scroll", "grab", "grabbing" -> MOVE
                    "not-allowed", "no-drop", "pirate" -> NOT_ALLOWED
                    "ew-resize", "col-resize", "sb_h_double_arrow", "e-resize", "w-resize" -> RESIZE_EW
                    "ns-resize", "row-resize", "sb_v_double_arrow", "n-resize", "s-resize" -> RESIZE_NS
                    "none" -> NONE
                    else -> null
                }
                if (mapped != null) return mapped
            }
            return null
        }
    }
}
