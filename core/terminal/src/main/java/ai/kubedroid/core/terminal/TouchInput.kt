package ai.kubedroid.core.terminal

import com.johnan.terminal.core.MouseEvent
import com.johnan.terminal.core.MouseButton
import com.johnan.terminal.core.PointerMouseEvent

/**
 * Touch → terminal mouse-protocol encoding (SGR 1006).
 *
 * All coordinates crossing this boundary are untrusted (finger pixels,
 * layout passes): every entry point guards NaN/Inf, clamps to the grid, and
 * returns `null` instead of emitting a malformed sequence — a zero-cell
 * terminal must never produce `\x1b[<0;1;1M` for a phantom tap.
 */
object TouchInput {

    /** Minimum movement before a touch becomes a swipe (device px). */
    const val DEFAULT_TAP_SLOP_PX = 16f

    /**
     * SGR 1006 press at grid cell ([row], [col]) (0-based, may be out of
     * range or non-finite). Returns `null` when the grid is empty or the
     * coordinate is not a finite number.
     */
    fun encodeTap(row: Float, col: Float, rows: Int, cols: Int): String? =
        encode(MouseEvent.Press, MouseButton.LEFT, row, col, rows, cols)

    /** Matching SGR 1006 release (`m` suffix) for [encodeTap]. */
    fun encodeRelease(row: Float, col: Float, rows: Int, cols: Int): String? =
        encode(MouseEvent.Release, MouseButton.LEFT, row, col, rows, cols)

    /** SGR 1006 wheel-up (`64`) — one notch. */
    fun encodeWheelUp(): String? = encodeWheel(MouseEvent.WheelUp)

    /** SGR 1006 wheel-down (`65`) — one notch. */
    fun encodeWheelDown(): String? = encodeWheel(MouseEvent.WheelDown)

    private fun encodeWheel(type: MouseEvent): String? =
        PointerMouseEvent(type = type, button = MouseButton.NONE, row = 0, col = 0)
            .encode(sgrMode = true)

    private fun encode(
        type: MouseEvent,
        button: MouseButton,
        row: Float,
        col: Float,
        rows: Int,
        cols: Int,
    ): String? {
        if (rows <= 0 || cols <= 0) return null
        if (!row.isFinite() || !col.isFinite()) return null
        val row0 = row.toInt().coerceIn(0, rows - 1)
        val col0 = col.toInt().coerceIn(0, cols - 1)
        return PointerMouseEvent(
            type = type,
            button = button,
            row = row0,
            col = col0,
        ).encode(sgrMode = true)
    }
}

/**
 * Swipe → wheel accumulator with tap disambiguation.
 *
 * A touch that never leaves [slopPx] is a tap (caller sends
 * [TouchInput.encodeTap]); once it leaves the slop circle, every
 * [cellHeightPx] of vertical travel emits one wheel notch in the travel
 * direction — momentum flings keep producing notches from residual velocity
 * until [onTouchUp].
 */
class SwipeWheelEncoder(
    private val slopPx: Float = TouchInput.DEFAULT_TAP_SLOP_PX,
    private val cellHeightPx: Float,
) {
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var travelling = false
    private var distance = 0f
    private var active = false

    /** Starts a touch at pixel ([x], [y]). */
    fun onTouchDown(x: Float, y: Float) {
        active = true
        travelling = false
        distance = 0f
        downX = x
        downY = y
        lastY = y
    }

    /**
     * Tracks a move; returns the wheel notches it earned (possibly empty).
     * Movement below the slop circle accumulates without emitting.
     */
    fun onTouchMove(x: Float, y: Float): List<String> {
        if (!active) return emptyList()
        if (!travelling) {
            val dx = x - downX
            val dy = y - downY
            if (dx * dx + dy * dy < slopPx * slopPx) return emptyList()
            travelling = true
        }
        val delta = lastY - y // finger up → content up → wheel-up
        lastY = y
        if (cellHeightPx <= 0f) return emptyList()
        distance += delta
        val notches = mutableListOf<String>()
        while (distance >= cellHeightPx) {
            distance -= cellHeightPx
            TouchInput.encodeWheelUp()?.let(notches::add)
        }
        while (distance <= -cellHeightPx) {
            distance += cellHeightPx
            TouchInput.encodeWheelDown()?.let(notches::add)
        }
        return notches
    }

    /**
     * Ends the touch. Returns `"tap"` when the gesture never left the slop
     * circle (caller should send a cell tap), `null` otherwise.
     */
    fun onTouchUp(): String? {
        if (!active) return null
        active = false
        return if (!travelling) "tap" else null
    }
}
