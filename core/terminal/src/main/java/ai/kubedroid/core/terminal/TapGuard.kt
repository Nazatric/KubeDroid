package ai.kubedroid.core.terminal

/**
 * Tap-vs-copy separation (device bug 01:22: a habitual double-tap to
 * "focus" the prompt reached OpenCode as a TUI double-click — it
 * selected the word under the finger and toasted `Copied to clipboard`).
 *
 * Only the FIRST tap in a cell inside [windowMs] is forwarded as SGR;
 * the reflex second tap still opens the keyboard (focus is handled by
 * the caller) but never reaches the TUI, so no double-click selection —
 * and therefore no accidental copy — can start.
 */
class TapGuard(private val windowMs: Long = DEFAULT_WINDOW_MS) {

    private var lastAtMs = Long.MIN_VALUE / 2
    private var lastRow = -1
    private var lastCol = -1

    /** True when the tap at ([row], [col]) may be forwarded as SGR. */
    fun forward(nowMs: Long, row: Int, col: Int): Boolean {
        val withinWindow = nowMs - lastAtMs in 0 until windowMs
        val duplicate = row == lastRow && col == lastCol && withinWindow
        lastAtMs = nowMs
        lastRow = row
        lastCol = col
        return !duplicate
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 300L
    }
}
