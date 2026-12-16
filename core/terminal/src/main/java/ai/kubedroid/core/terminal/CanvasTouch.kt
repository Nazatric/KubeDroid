package ai.kubedroid.core.terminal

/**
 * Pure gesture/frame primitives behind [TerminalCanvasView] — no
 * android.* types so the 120 Hz behavior is unit-testable on the JVM
 * (CI is the only compiler; no Robolectric).
 */

/**
 * Coalesces a burst of invalidations into ONE scheduled frame callback:
 * burst PTY output must draw at most once per display refresh (120 Hz)
 * instead of queueing one draw per write.
 *
 * Contract: while a frame is pending, further [request] calls are no-ops;
 * [onFrame] arms the next request again.
 */
class FrameCoalescer(private val schedule: () -> Unit) {

    private var pending = false

    /** True while a frame callback is scheduled (test introspection). */
    val isPending: Boolean get() = pending

    fun request() {
        if (pending) return
        pending = true
        schedule()
    }

    /** Called by the scheduler when the scheduled frame actually runs. */
    fun onFrame() {
        pending = false
    }
}

/**
 * Vertical travel → whole cells with the remainder carried: flings and
 * drags feed pixel deltas here and receive back the exact number of
 * cells/notches earned (0.6 + 0.6 cells yields exactly ONE notch —
 * smooth, no jitter, no lost distance). Sign-preserving: positive =
 * finger-up travel — natural direction (device bug 7): SGR wheel-DOWN
 * (65) in mouse mode, and scrollOffset shrink (toward the live
 * screen) in scrollback.
 */
class CellFeed(private val cellPx: Float) {

    private var remainder = 0f

    fun feed(px: Float): Int {
        if (cellPx <= 0f || px == 0f) return 0
        remainder += px
        val cells = (remainder / cellPx).toInt() // truncates toward zero
        remainder -= cells * cellPx
        return cells
    }

    fun reset() {
        remainder = 0f
    }
}

/**
 * Exponentially-smoothed single-axis finger velocity in px/s (screen
 * space: positive = finger moving down).
 *
 * The framework `VelocityTracker.computeVelocity` /
 * `ViewConfiguration.getScaledMinimumFlingVelocity` entry points are
 * gone from the compileSdk 37 stubs, so the native view estimates the
 * fling itself — pure and unit-tested instead of stub-hidden.
 */
class VelocityEstimate(private val smoothing: Float = 0.7f) {

    private var value = 0f

    /** Current smoothed velocity, px/s (positive = finger down). */
    val velocity: Float get() = value

    fun sample(pixelsPerSecond: Float) {
        value = smoothing * value + (1f - smoothing) * pixelsPerSecond
    }

    fun reset() {
        value = 0f
    }
}

/**
 * Tap/drag arbitration for the native view.
 *
 * Device bug (00:xx sluggish taps): Compose `detectTapGestures` waits
 * out the double-tap window (~300 ms) before invoking the tap. Here a
 * touch that never left the slop circle dispatches its tap
 * **synchronously as the return value of [up]** — the class holds no
 * clock and no timer, so a tap cannot be delayed: 0 ms by construction.
 */
class TouchDispatch(
    slopPx: Float,
    cellHeightPx: Float,
    cellWidthPx: Float = 0f,
    cols: Int = 0,
    rows: Int = 0,
) {
    private val swipe = SwipeWheelEncoder(
        slopPx = slopPx,
        cellHeightPx = cellHeightPx,
        cellWidthPx = cellWidthPx,
        cols = cols,
        rows = rows,
    )

    fun down(x: Float, y: Float) = swipe.onTouchDown(x, y)

    /** Wheel notches earned by the move (mouse mode feeds these to the PTY). */
    fun move(x: Float, y: Float): List<String> = swipe.onTouchMove(x, y)

    /** true = tap: the caller must dispatch it BEFORE returning from the input stage. */
    fun up(): Boolean = swipe.onTouchUp() == "tap"
}
