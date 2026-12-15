package ai.kubedroid.core.terminal

/**
 * Pure IME → PTY reducer for [TerminalCanvas]'s hidden text field.
 *
 * The field mirrors what the PTY already knows ([sent]); every
 * [onValueChange] turns the delta into exact bytes: appended text is
 * forwarded as-is (newlines become `\r` — a terminal Enter), deletions
 * become DEL (`\u007f`), and a same-length replacement (keyboard
 * suggestion picks) repairs via longest-common-prefix so the TUI never
 * sees doubled words. While an IME composition is open the reducer
 * returns null: composing text must never leak into the PTY early.
 *
 * The buffer is bounded so backspace keeps working against recent text
 * without growing without limit: past [maxBuffer] the oldest half is
 * dropped from the mirror (already delivered — nothing to re-send).
 */
class ImeInputReducer(private val maxBuffer: Int = DEFAULT_MAX_BUFFER) {

    /** What the PTY has already received (the field mirror). */
    var sent: String = ""
        private set

    /**
     * Bytes to write to the PTY for the field becoming [next], or null
     * while [composing] (hold — wait for the commit).
     */
    fun onValueChange(next: String, composing: Boolean): String? {
        if (composing) return null
        val prev = sent
        val payload = when {
            next.startsWith(prev) -> next.removePrefix(prev)
            prev.startsWith(next) -> DEL.repeat(prev.length - next.length)
            else -> {
                var common = 0
                while (common < prev.length &&
                    common < next.length &&
                    prev[common] == next[common]
                ) {
                    common++
                }
                DEL.repeat(prev.length - common) + next.substring(common)
            }
        }
        sent = if (next.length > maxBuffer) {
            next.takeLast(maxBuffer / 2)
        } else {
            next
        }
        return payload.replace("\n", "\r")
    }

    /**
     * Drops the mirror WITHOUT emitting bytes — the caller wiped the
     * hidden field (quick-bar command injection, focus loss after a
     * modal) so nothing may flush later as a stray duplicate.
     */
    fun forget() {
        sent = ""
    }

    companion object {
        const val DEFAULT_MAX_BUFFER = 200
        private const val DEL = "\u007f"
    }
}
