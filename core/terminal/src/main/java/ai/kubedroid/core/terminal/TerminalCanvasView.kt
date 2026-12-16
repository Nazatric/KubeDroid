package ai.kubedroid.core.terminal

import android.content.Context
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import com.johnan.terminal.core.TerminalCell
import com.johnan.terminal.core.TerminalColor
import com.johnan.terminal.core.TerminalScreenState
import ai.kubedroid.core.design.R as DesignR

/** Alt-screen wheel substitutes: DECCKM-off cursor Up/Down keys. */
private const val ARROW_UP = "\u001b[A"
private const val ARROW_DOWN = "\u001b[B"

/**
 * Native hardware-accelerated terminal renderer (Horus / Termux
 * pattern) replacing the per-cell Compose `Canvas` + `TextMeasurer`
 * loop (device report: scrolling/typing/tapping felt laggy on the
 * 120 Hz POCO X7 Pro).
 *
 * Speed model:
 *  - `android.graphics.Canvas` + cached `Paint`/JetBrains Mono
 *    `Typeface`, contiguous same-style runs batched into ONE
 *    `drawText` per run (no per-cell measurement, no text-measurer
 *    allocations per frame);
 *  - dirty-flag frame coalescing ([FrameCoalescer] + `postInvalidateOnAnimation`)
 *    so a burst of PTY output draws at most once per display refresh;
 *  - taps dispatch **synchronously on `ACTION_UP`** through
 *    [TouchDispatch] — it holds no clock, so the 300 ms double-tap
 *    wait of `detectTapGestures` is gone by construction;
 *  - drags/flings run through a smoothed [VelocityEstimate] + `OverScroller`:
 *    mouse-reporting mode emits SGR-1006 wheel notches at the fling's
 *    velocity, plain shells scroll the scrollback smoothly per frame.
 */
class TerminalCanvasView(context: Context) : View(context) {

    // ------------------------------------------------------------- render input
    var state: TerminalScreenState? = null
    var grid: TerminalGrid? = null
    var cellWidthPx: Float = 0f
    var cellHeightPx: Float = 0f
    var scrollOffset: Int = 0
    var fontSizePx: Float = 0f
    /** Theme defaults (Part 2): canvas backdrop + fallback text color. */
    var defaultBg: Int = 0xFF000000.toInt()
    var defaultFg: Int = 0xFFE0E0E0.toInt()
    /** True when the TUI asked for SGR mouse reporting (wheel → PTY). */
    var mouseReporting: Boolean = false

    /** True on the alternate screen (?1049h) — wheel becomes arrows. */
    var altScreen: Boolean = false

    // ------------------------------------------------------------- callbacks
    var onTapCell: ((row: Int, col: Int) -> Unit)? = null
    var onWheel: ((sequence: String) -> Unit)? = null
    var onScrollCells: ((cells: Int) -> Unit)? = null
    var onZoom: ((factor: Float) -> Unit)? = null

    // ------------------------------------------------------------- frame coalescing
    private val coalescer = FrameCoalescer { postInvalidateOnAnimation() }

    /** Burst-safe invalidate: N requests between frames → ONE draw. */
    fun invalidateCoalesced() {
        coalescer.request()
    }

    // ------------------------------------------------------------- paints
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = runCatching {
            context.resources.getFont(DesignR.font.jetbrainsmono_regular)
        }.getOrNull() ?: Typeface.MONOSPACE
        isSubpixelText = true
    }
    private val boldPaint = Paint(textPaint).apply {
        typeface = Typeface.create(textPaint.typeface, Typeface.BOLD)
    }
    private val bgPaint = Paint()
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xD9FFFFFF.toInt()
    }

    // ------------------------------------------------------------- touch state
    private val slopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        .coerceAtLeast(with(resources.displayMetrics) { 8 * density })
    private var dispatch: TouchDispatch? = null
    private var dispatchCellHeight = 0f
    private var dispatchCellWidth = 0f
    private var dispatchCols = 0
    private var dispatchRows = 0
    // Last touch cell — fling notches keep the pointer position even
    // after the finger lifted.
    private var lastTouchCol = 1
    private var lastTouchRow = 1
    private val scroller = OverScroller(context)
    private var flingActive = false
    private var flingPrevY = 0
    private var scrollFeed = CellFeed(0f)
    private var feedCellHeight = 0f
    private var lastRawY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    // Fling velocity: smoothed screen-space px/s (positive = finger
    // down) sampled from MOVE deltas — no VelocityTracker dependency.
    private val velocity = VelocityEstimate()
    private var lastVelY = 0f
    private var lastVelT = 0L
    private val minFlingPxPerSec: Float
        get() = 50f * resources.displayMetrics.density // ≈ ViewConfiguration default

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                onZoom?.invoke(detector.scaleFactor)
                return true
            }
        },
    )

    /** Cell-accumulated travel feed, rebuilt when cell metrics change. */
    private fun feed(): CellFeed {
        if (feedCellHeight != cellHeightPx) {
            feedCellHeight = cellHeightPx
            scrollFeed = CellFeed(cellHeightPx)
        }
        return scrollFeed
    }

    private fun touchDispatch(): TouchDispatch {
        val height = cellHeightPx
        val cols = grid?.cols ?: 0
        val rows = grid?.rows ?: 0
        val current = dispatch
        if (current == null ||
            dispatchCellHeight != height ||
            dispatchCellWidth != cellWidthPx ||
            dispatchCols != cols ||
            dispatchRows != rows
        ) {
            dispatchCellHeight = height
            dispatchCellWidth = cellWidthPx
            dispatchCols = cols
            dispatchRows = rows
            dispatch = TouchDispatch(
                slopPx = slopPx,
                cellHeightPx = height,
                cellWidthPx = cellWidthPx,
                cols = cols,
                rows = rows,
            ).also { it.down(downX, downY) }
        }
        return requireNotNull(dispatch)
    }

    /** Remember the cell under ([x], [y]) for wheel/fling position. */
    private fun trackTouchCell(x: Float, y: Float) {
        val g = grid ?: return
        val cell = TerminalLayout.cellAt(
            x = x,
            y = y,
            cellWidthPx = cellWidthPx,
            cellHeightPx = cellHeightPx,
            cols = g.cols,
            rows = g.rows,
        ) ?: return
        lastTouchCol = cell.col + 1
        lastTouchRow = cell.row + 1
    }

    // ------------------------------------------------------------- input
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopFling()
                downX = event.x
                downY = event.y
                trackTouchCell(event.x, event.y)
                lastRawY = event.y
                dragging = false
                dispatch = null
                dispatchCellHeight = cellHeightPx
                velocity.reset()
                lastVelY = event.y
                lastVelT = event.eventTime
                touchDispatch().down(downX, downY)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (dx * dx + dy * dy > slopPx * slopPx) dragging = true
                }
                if (!dragging) return true
                val now = event.eventTime
                val dt = now - lastVelT
                if (dt >= 8) {
                    velocity.sample((event.y - lastVelY) / dt * 1000f)
                    lastVelY = event.y
                    lastVelT = now
                }
                trackTouchCell(event.x, event.y)
                if (mouseReporting) {
                    // Mouse mode: cell-stepped SGR wheel notches.
                    touchDispatch().move(event.x, event.y).forEach { notch ->
                        onWheel?.invoke(notch)
                    }
                } else {
                    // Raw finger travel, cell-accumulated — pixel-smooth,
                    // remainder carried (no jitter).
                    val cells = feed().feed(lastRawY - event.y)
                    lastRawY = event.y
                    if (cells != 0) {
                        if (altScreen) {
                            // Natural direction (device bug 7): positive
                            // cells = finger UP = view later content →
                            // Down arrow; finger DOWN → Up arrow.
                            if (cells > 0) {
                                repeat(cells) { onWheel?.invoke(ARROW_DOWN) }
                            } else {
                                repeat(-cells) { onWheel?.invoke(ARROW_UP) }
                            }
                        } else {
                            onScrollCells?.invoke(cells)
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    // 0 ms tap: synchronous dispatch, no double-tap timer.
                    val cell = touchDispatch()
                    if (cell.up()) {
                        val g = grid
                        val tapped = if (g != null) {
                            TerminalLayout.cellAt(
                                x = event.x,
                                y = event.y,
                                cellWidthPx = cellWidthPx,
                                cellHeightPx = cellHeightPx,
                                cols = g.cols,
                                rows = g.rows,
                            )
                        } else {
                            null
                        }
                        if (tapped != null) onTapCell?.invoke(tapped.row, tapped.col)
                    }
                } else {
                    // Screen-space velocity: finger flings up → negative →
                    // OverScroller moves currY down-negative → computeScroll
                    // delta (prev - curr) positive = finger-up momentum
                    // (natural: view later content, device bug 7).
                    if (kotlin.math.abs(velocity.velocity) >= minFlingPxPerSec) {
                        startFling(velocity.velocity.toInt())
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                stopFling()
                return true
            }
        }
        return true
    }

    /** Free-space fling in px; per-frame deltas feed wheel or scrollback. */
    private fun startFling(velocityYPx: Int) {
        scroller.fling(
            0,
            0,
            0,
            velocityYPx,
            0,
            0,
            Int.MIN_VALUE / 2,
            Int.MAX_VALUE / 2,
        )
        flingPrevY = 0
        flingActive = true
        postInvalidateOnAnimation()
    }

    private fun stopFling() {
        flingActive = false
        if (!scroller.isFinished) scroller.forceFinished(true)
    }

    // ------------------------------------------------------------- draw
    override fun computeScroll() {
        if (!flingActive) return
        if (scroller.computeScrollOffset()) {
            val currY = scroller.currY
            val delta = flingPrevY - currY // finger-up positive, like MOVE
            flingPrevY = currY
            if (delta != 0) {
                val cells = feed().feed(delta.toFloat())
                if (mouseReporting) {
                    // Natural direction (device bug 7): positive cells =
                    // finger-up momentum → wheel-down (65), and the
                    // mirror for finger-down → wheel-up (64).
                    if (cells > 0) {
                        repeat(cells) {
                            onWheel?.invoke(
                                TouchInput.encodeWheelDown(lastTouchCol, lastTouchRow)
                                    ?: return@repeat,
                            )
                        }
                    } else if (cells < 0) {
                        repeat(-cells) {
                            onWheel?.invoke(
                                TouchInput.encodeWheelUp(lastTouchCol, lastTouchRow)
                                    ?: return@repeat,
                            )
                        }
                    }
                } else if (cells != 0) {
                    if (altScreen) {
                        if (cells > 0) {
                            repeat(cells) { onWheel?.invoke(ARROW_DOWN) }
                        } else {
                            repeat(-cells) { onWheel?.invoke(ARROW_UP) }
                        }
                    } else {
                        onScrollCells?.invoke(cells)
                    }
                }
            }
            postInvalidateOnAnimation()
        } else {
            flingActive = false
        }
    }

    override fun onDraw(canvas: AndroidCanvas) {
        super.onDraw(canvas)
        coalescer.onFrame()
        val state = this.state ?: return
        val grid = this.grid ?: return
        if (cellWidthPx <= 0f || cellHeightPx <= 0f) return
        textPaint.textSize = fontSizePx
        boldPaint.textSize = fontSizePx
        val visible = windowRows(state, grid.rows, scrollOffset)
        visible.forEachIndexed { index, row ->
            drawRow(canvas, row, index, state, grid)
        }
    }

    private fun drawRow(
        canvas: AndroidCanvas,
        row: Array<TerminalCell>,
        screenRow: Int,
        state: TerminalScreenState,
        grid: TerminalGrid,
    ) {
        val top = TerminalLayout.bgTop(screenRow, cellHeightPx)
        val baseline = top - textPaint.fontMetrics.ascent
        var runStart = 0
        while (runStart < row.size) {
            val head = row[runStart]
            var runEnd = runStart + 1
            while (runEnd < row.size && sameStyle(head, row[runEnd])) runEnd++
            val runText = buildString(runEnd - runStart) {
                for (i in runStart until runEnd) append(row[i].char)
            }
            val reversed = head.reverse
            val fgRgb = TerminalColor.toRgbInt(
                terminalColor = if (reversed) head.backgroundColor else head.foregroundColor,
                palette = null,
                isDark = true,
                isBackground = reversed,
            )
            val bgRgb = TerminalColor.toRgbInt(
                terminalColor = if (reversed) head.foregroundColor else head.backgroundColor,
                palette = null,
                isDark = true,
                isBackground = !reversed,
            )
            val left = runStart * cellWidthPx
            if (bgRgb != TerminalColor.TRANSPARENT_RGB) {
                // +1px overlap (TerminalLayout.bgHeight/bgWidth): fractional
                // cell metrics must never leave a subpixel OLED scanline gap.
                canvas.drawRect(
                    left,
                    top,
                    left + TerminalLayout.bgWidth(runEnd - runStart, cellWidthPx),
                    top + TerminalLayout.bgHeight(cellHeightPx),
                    bgPaint.apply { color = (bgRgb or 0xFF000000.toInt()) },
                )
            }
            var fg = if (fgRgb == TerminalColor.TRANSPARENT_RGB) {
                defaultFg
            } else {
                fgRgb or 0xFF000000.toInt()
            }
            if (head.dim) fg = (fg and 0x00FFFFFF) or (0x99 shl 24)
            val paint = if (head.bold) boldPaint else textPaint
            paint.color = fg
            canvas.drawText(runText, left, baseline, paint)
            if (head.underline) {
                canvas.drawLine(
                    left,
                    top + cellHeightPx - 1.5f,
                    runEnd * cellWidthPx,
                    top + cellHeightPx - 1.5f,
                    bgPaint.apply { color = fg; strokeWidth = 1.5f },
                )
            }
            runStart = runEnd
        }

        // Block cursor on the live screen only.
        if (scrollOffset == 0 && state.cursorVisible &&
            screenRow == state.cursorRow && state.cursorCol in 0 until grid.cols
        ) {
            canvas.drawRect(
                state.cursorCol * cellWidthPx,
                top,
                (state.cursorCol + 1) * cellWidthPx,
                top + cellHeightPx,
                cursorPaint,
            )
        }
    }
}

/** Live rows + scrollback window ending [scrollOffset] rows above bottom. */
private fun windowRows(
    state: TerminalScreenState,
    visible: Int,
    scrollOffset: Int,
): List<Array<TerminalCell>> {
    if (visible <= 0) return emptyList()
    val full = if (state.scrollback.isEmpty()) {
        state.rows
    } else {
        state.scrollback + state.rows
    }
    val offset = TerminalLayout.clampScroll(scrollOffset, state.scrollback.size)
    val end = (full.size - offset).coerceAtLeast(0)
    val start = (end - visible).coerceAtLeast(0)
    return full.subList(start, end)
}

private fun sameStyle(a: TerminalCell, b: TerminalCell): Boolean =
    a.foregroundColor == b.foregroundColor &&
        a.backgroundColor == b.backgroundColor &&
        a.bold == b.bold &&
        a.italic == b.italic &&
        a.underline == b.underline &&
        a.reverse == b.reverse &&
        a.dim == b.dim
