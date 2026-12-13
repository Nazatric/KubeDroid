package ai.kubedroid.core.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.SoftwareKeyboardController

/**
 * Focus + IME bridge between the touch UI and the hidden text field
 * inside [TerminalCanvas] (device bug 01:17–01:45: tapping "Ask
 * anything…" only forwarded an SGR click — the soft keyboard never
 * opened, so OpenCode was untappable).
 *
 * The canvas attaches the composition-local [SoftwareKeyboardController]
 * and applies [focusRequester] to its hidden field; every tap calls
 * [show] so focus and the IME come up together, and the ⌨ pill in the
 * quick bar calls [toggle] for one-tap show/hide anytime.
 */
class TerminalInputBridge {

    internal val focusRequester = FocusRequester()

    /** Attached by the canvas (composition-local; may be null early). */
    internal var keyboard: SoftwareKeyboardController? = null

    /**
     * Best-effort IME visibility for the ⌨ pill — flips on show/hide and
     * clears when the hidden field loses focus (system back closes the
     * keyboard without going through [hide]). Read by the UI; written
     * only through [show]/[hide]/[onFocusLost].
     */
    var keyboardVisible by mutableStateOf(false)

    /** Requests focus on the hidden field and opens the soft keyboard. */
    fun show() {
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
        keyboardVisible = true
    }

    fun hide() {
        keyboard?.hide()
        keyboardVisible = false
    }

    fun toggle() {
        if (keyboardVisible) hide() else show()
    }

    internal fun onFocusLost() {
        keyboardVisible = false
    }
}
