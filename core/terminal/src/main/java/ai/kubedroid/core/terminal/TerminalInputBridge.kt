package ai.kubedroid.core.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Focus + IME bridge between the touch UI and the hidden text field
 * inside [TerminalCanvas] (device bug 01:17–01:45: tapping "Ask
 * anything…" only forwarded an SGR click — the soft keyboard never
 * opened, so OpenCode was untappable).
 *
 * The canvas wires [onShowKeyboard]/[onHideKeyboard] from its
 * composition-local keyboard controller and applies [focusRequester] to
 * its hidden field; every tap calls [show] so focus and the IME come up
 * together, and the ⌨ pill in the quick bar calls [toggle] for one-tap
 * show/hide anytime. Lambdas (not the controller type) keep this class
 * free of compose-ui keyboard API imports.
 */
class TerminalInputBridge {

    internal val focusRequester = FocusRequester()

    /** Set every composition by [TerminalCanvas]; null before attach. */
    internal var onShowKeyboard: (() -> Unit)? = null
    internal var onHideKeyboard: (() -> Unit)? = null

    /**
     * Best-effort IME visibility for the ⌨ pill — flips on show/hide and
     * clears when the hidden field loses focus (system back closes the
     * keyboard without going through [hide]). Read by the UI; written
     * only through [show]/[hide]/[onFocusLost].
     */
    var keyboardVisible by mutableStateOf(false)

    /** IME → PTY delta reducer — one owner, cleared with the field. */
    val reducer = ImeInputReducer()

    /** Value of the hidden BasicTextField (kept here so the quick bar
     *  can wipe it: device bug 00:12 — `/connect` typed into the Connect
     *  dialog's search came from a leftover IME buffer flushing after
     *  the command injection). */
    var imeValue by mutableStateOf(TextFieldValue(""))

    /** Requests focus on the hidden field and opens the soft keyboard. */
    fun show() {
        runCatching { focusRequester.requestFocus() }
        onShowKeyboard?.invoke()
        keyboardVisible = true
    }

    fun hide() {
        onHideKeyboard?.invoke()
        keyboardVisible = false
    }

    fun toggle() {
        if (keyboardVisible) hide() else show()
    }

    /**
     * Wipes the hidden field and the reducer mirror WITHOUT writing to
     * the PTY. Every quick-bar command calls this BEFORE injecting so
     * no leftover IME text can double-type into the TUI (device bug
     * 00:12–00:16), and focus loss after a modal/picker does the same.
     */
    fun clearPendingInput() {
        imeValue = TextFieldValue(text = "", selection = TextRange(0))
        reducer.forget()
    }

    internal fun onFocusLost() {
        keyboardVisible = false
        clearPendingInput()
    }
}
