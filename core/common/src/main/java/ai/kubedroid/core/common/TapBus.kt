package ai.kubedroid.core.common

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * P2: tap-coordinate broadcast from the MCP input tools
 * (`linux_gui_input`, `apk_tap`) to the Live preview, which renders an
 * animated AI tap indicator at (x, y). Hot flow with a small buffer —
 * collectors only see taps emitted after they subscribe.
 */
object TapBus {

    data class TapEvent(val x: Int, val y: Int, val source: String)

    private val _events = MutableSharedFlow<TapEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    fun broadcast(x: Int, y: Int, source: String) {
        _events.tryEmit(TapEvent(x, y, source))
    }

    /**
     * Pure gate: only CLICK-family actions move a pointer that the
     * preview should visualize (move/drag/type/key do not produce a
     * discrete tap point at the final coordinates).
     */
    fun tapAction(action: String?): Boolean =
        action in setOf("click", "rightclick", "dblclick", "tap")
}
