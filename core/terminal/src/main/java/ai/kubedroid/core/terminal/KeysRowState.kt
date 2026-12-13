package ai.kubedroid.core.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Observable chips of the ⌨ Keys row (locked modifiers render filled). */
data class KeysRowUi(
    val ctrlLocked: Boolean = false,
    val ctrlPending: Boolean = false,
    val altLocked: Boolean = false,
    val altPending: Boolean = false,
)

/** Special keys on the ⌨ Keys row (letter keys go through [pressChar]). */
enum class KeysRowKey {
    ESC, TAB, UP, DOWN, LEFT, RIGHT, CTRL_C, ENTER, PASTE,
}

/**
 * State machine for the ⌨ Keys row.
 *
 * Modifiers: a tap arms a one-shot (applies to the next key, then clears),
 * a second tap within [DOUBLE_TAP_MS] locks it until tapped again — the
 * mobile-terminal convention (Horus-style).
 *
 * Sequences follow xterm: Ctrl+char = `code and 0x1f`, Alt+char = `ESC`
 * prefix, Ctrl/Alt arrows = `CSI 1 ; {5,3,7} {A,B,C,D}`, plain arrows
 * honour DECCKM (application cursor keys). [KeysRowKey.PASTE] resolves to
 * null — the caller owns the clipboard.
 */
class KeysRowState(private val nowMs: () -> Long = System::currentTimeMillis) {

    var ui by mutableStateOf(KeysRowUi())
        private set

    private var lastCtrlTap = Long.MIN_VALUE / 4
    private var lastAltTap = Long.MIN_VALUE / 4

    fun tapCtrl() {
        val t = nowMs()
        val doubleTap = t - lastCtrlTap <= DOUBLE_TAP_MS
        lastCtrlTap = t
        ui = when {
            ui.ctrlLocked -> ui.copy(ctrlLocked = false, ctrlPending = false)
            ui.ctrlPending && doubleTap -> ui.copy(ctrlLocked = true, ctrlPending = false)
            else -> ui.copy(ctrlPending = true, ctrlLocked = false)
        }
    }

    fun tapAlt() {
        val t = nowMs()
        val doubleTap = t - lastAltTap <= DOUBLE_TAP_MS
        lastAltTap = t
        ui = when {
            ui.altLocked -> ui.copy(altLocked = false, altPending = false)
            ui.altPending && doubleTap -> ui.copy(altLocked = true, altPending = false)
            else -> ui.copy(altPending = true, altLocked = false)
        }
    }

    /** Resolves a special key to the bytes to write, consuming one-shots. */
    fun press(key: KeysRowKey, applicationCursor: Boolean = false): String? {
        val ctrl = ui.ctrlLocked || ui.ctrlPending
        val alt = ui.altLocked || ui.altPending
        val sequence = when (key) {
            KeysRowKey.ESC -> if (alt) "$ESC$ESC" else ESC
            KeysRowKey.TAB -> if (alt) "$ESC\t" else "\t"
            KeysRowKey.UP -> arrow('A', ctrl, alt, applicationCursor)
            KeysRowKey.DOWN -> arrow('B', ctrl, alt, applicationCursor)
            KeysRowKey.RIGHT -> arrow('C', ctrl, alt, applicationCursor)
            KeysRowKey.LEFT -> arrow('D', ctrl, alt, applicationCursor)
            KeysRowKey.CTRL_C -> CTRL_C_BYTE
            KeysRowKey.ENTER -> when {
                ctrl -> "\n"
                alt -> "$ESC\r"
                else -> "\r"
            }
            KeysRowKey.PASTE -> null
        }
        consumeOneShots()
        return sequence
    }

    /** Resolves a printable character with the armed modifiers. */
    fun pressChar(ch: Char): String? {
        val ctrl = ui.ctrlLocked || ui.ctrlPending
        val alt = ui.altLocked || ui.altPending
        val sequence = when {
            ctrl && alt -> ESC + ctrlByte(ch)
            ctrl -> ctrlByte(ch)
            alt -> "$ESC$ch"
            else -> ch.toString()
        }
        consumeOneShots()
        return sequence
    }

    private fun consumeOneShots() {
        var next = ui
        if (next.ctrlPending) next = next.copy(ctrlPending = false)
        if (next.altPending) next = next.copy(altPending = false)
        ui = next
    }

    private fun arrow(direction: Char, ctrl: Boolean, alt: Boolean, app: Boolean): String {
        val modifier = when {
            ctrl && alt -> "7"
            ctrl -> "5"
            alt -> "3"
            else -> null
        }
        return if (modifier == null) {
            if (app) "${ESC}O$direction" else "$ESC[$direction"
        } else {
            "$ESC[1;$modifier$direction"
        }
    }

    /** Ctrl maps the printable ASCII range onto C0 via `and 0x1f`. */
    private fun ctrlByte(ch: Char): String {
        val code = ch.code
        return if (code in 0x20..0x7E) {
            (code and 0x1f).toChar().toString()
        } else {
            ch.toString()
        }
    }

    companion object {
        const val DOUBLE_TAP_MS = 300L
        private const val ESC = "\u001b"
        private const val CTRL_C_BYTE = "\u0003"
    }
}
