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

    /**
     * SGR 1006 wheel-up (`64`) — one notch at 1-based ([col], [row])
     * (the cell under the finger; defaults to the origin cell so older
     * call sites keep their exact `\u001b[<64;1;1M` shape).
     */
    fun encodeWheelUp(col: Int = 1, row: Int = 1): String? =
        encodeWheel(MouseEvent.WheelUp, col, row)

    /** SGR 1006 wheel-down (`65`) — one notch at ([col], [row]). */
    fun encodeWheelDown(col: Int = 1, row: Int = 1): String? =
        encodeWheel(MouseEvent.WheelDown, col, row)

    private fun encodeWheel(type: MouseEvent, col: Int, row: Int): String? =
        PointerMouseEvent(
            type = type,
            button = MouseButton.NONE,
            row = (row - 1).coerceAtLeast(0),
            col = (col - 1).coerceAtLeast(0),
        ).encode(sgrMode = true)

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
 * [cellHeightPx]/2 of vertical travel emits one wheel notch — 2–3
 * notches per cell of finger travel (device bug 7: one notch per cell
 * felt laggy). Direction is NATURAL mobile scrolling: finger UP emits
 * wheel-down (`\x1b[<65;…M`), finger DOWN emits wheel-up (`\x1b[<64;…M`).
 * Momentum flings keep producing notches from residual velocity until
 * [onTouchUp].
 */
class SwipeWheelEncoder(
    private val slopPx: Float = TouchInput.DEFAULT_TAP_SLOP_PX,
    private val cellHeightPx: Float,
    /** Grid metrics for positioned wheel notches (0 = legacy origin). */
    private val cellWidthPx: Float = 0f,
    private val cols: Int = 0,
    private val rows: Int = 0,
) {
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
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
        lastX = x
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
        val delta = lastY - y // finger up → natural scroll: content follows up → wheel-down
        lastX = x
        lastY = y
        if (cellHeightPx <= 0f) return emptyList()
        distance += delta
        // Notches carry the cell under the finger — OpenTUI lists
        // position the hover target from the wheel event coordinates.
        val col = if (cellWidthPx > 0f && cols > 0) {
            (lastX / cellWidthPx).toInt().coerceIn(0, cols - 1) + 1
        } else {
            1
        }
        val row = if (rows > 0) {
            (lastY / cellHeightPx).toInt().coerceIn(0, rows - 1) + 1
        } else {
            1
        }
        // Natural direction (device bug 7): finger UP = scroll down =
        // SGR wheel-down (65); finger DOWN = scroll up = wheel-up (64).
        // Threshold = half a cell → 2 notches per cell height.
        val notch = cellHeightPx / 2f
        val notches = mutableListOf<String>()
        while (distance >= notch) {
            distance -= notch
            TouchInput.encodeWheelDown(col, row)?.let(notches::add)
        }
        while (distance <= -notch) {
            distance += notch
            TouchInput.encodeWheelUp(col, row)?.let(notches::add)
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
