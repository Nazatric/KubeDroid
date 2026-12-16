package ai.kubedroid.core.terminal

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pure grid/viewport math for the touch renderer — kept free of Compose
 * so the mapping gates (zero-cell, NaN, clamping) run on the JVM.
 */
object TerminalLayout {

    /** Pinch-zoom font bounds, in sp (task contract: 8–20sp). */
    const val MIN_FONT_SP = 8f
    const val MAX_FONT_SP = 20f
    const val DEFAULT_FONT_SP = 14f

    /** Clamps a zoomed font size into the supported band. */
    fun clampFontSp(value: Float): Float =
        when {
            value.isNaN() -> DEFAULT_FONT_SP
            else -> value.coerceIn(MIN_FONT_SP, MAX_FONT_SP)
        }

    /**
     * Grid size for a viewport and cell metrics.
     * Returns a zero grid (never negative) when the viewport or cell has
     * no measurable size — callers must skip resize in that case.
     */
    fun gridFor(
        widthPx: Float,
        heightPx: Float,
        cellWidthPx: Float,
        cellHeightPx: Float,
    ): TerminalGrid {
        if (!widthPx.isFinite() || !heightPx.isFinite()) return TerminalGrid(0, 0)
        if (cellWidthPx <= 0f || cellHeightPx <= 0f) return TerminalGrid(0, 0)
        val cols = floor(widthPx / cellWidthPx).toInt().coerceAtLeast(0)
        val rows = floor(heightPx / cellHeightPx).toInt().coerceAtLeast(0)
        return TerminalGrid(cols = cols, rows = rows)
    }

    /**
     * Maps a touch position to a 0-based grid cell, clamped into the
     * grid. Returns `null` for NaN/Inf coordinates or an empty grid —
     * the phantom-tap guard.
     */
    fun cellAt(
        x: Float,
        y: Float,
        cellWidthPx: Float,
        cellHeightPx: Float,
        cols: Int,
        rows: Int,
    ): GridCell? {
        if (cols <= 0 || rows <= 0) return null
        if (cellWidthPx <= 0f || cellHeightPx <= 0f) return null
        if (!x.isFinite() || !y.isFinite()) return null
        val col = floor(x / cellWidthPx).toInt().coerceIn(0, cols - 1)
        val row = floor(y / cellHeightPx).toInt().coerceIn(0, rows - 1)
        return GridCell(row = row, col = col)
    }

    /**
     * Row background top — identical to the text origin so glyphs and
     * their plate share one coordinate system.
     */
    fun bgTop(screenRow: Int, cellHeightPx: Float): Float = screenRow * cellHeightPx

    /**
     * Row background height: +1px overlap into the next row's rect.
     * Fractional cell heights (e.g. 8.4f) rasterize each drawRect edge
     * independently on 120 Hz OLED, leaving grey scanlines between rows
     * (device 00:05–00:11) — the overlap makes coverage continuous.
     */
    fun bgHeight(cellHeightPx: Float): Float = cellHeightPx + 1f

    /** Run background width — same +1px seam kill, across columns. */
    fun bgWidth(cells: Int, cellWidthPx: Float): Float = cells * cellWidthPx + 1f

    /**
     * Scrollback offset (rows above the live screen) clamped into
     * `[0, scrollbackRows]`; NaN/absurd inputs collapse to the nearest
     * valid edge.
     */
    fun clampScroll(offset: Int, scrollbackRows: Int): Int {
        val max = scrollbackRows.coerceAtLeast(0)
        return offset.coerceIn(0, max)
    }

    /**
     * Smart IME policy (device bug 2): the hidden keyboard must open
     * for taps that actually aim at the cursor/composer — OpenCode's
     * "Ask anything…" prompt sits ~48–65% of the grid height, which the
     * old bottom-quarter-only heuristic never reached — and must stay
     * CLOSED for modal-list taps far away from the cursor.
     *
     * Opens when:
     *  - mouse tracking is OFF (the keyboard IS the input path), or
     *  - the tap lands within 2 rows of the live cursor (composer
     *    vicinity — `cursorRow == tappedRow` opens), or
     *  - the tap is in the strict bottom quarter (`tappedRow >
     *    rows * 3 / 4`; the boundary row itself is NOT enough, so an
     *    away-from-cursor list tap at exactly 75% stays closed).
     *
     * The pinned ⌨ pill bypasses this policy (instant toggle).
     */
    fun shouldOpenIme(
        cursorRow: Int,
        tappedRow: Int,
        rows: Int,
        mouseTrackingOn: Boolean,
    ): Boolean {
        if (!mouseTrackingOn) return true
        if (rows <= 0) return true
        if (abs(tappedRow - cursorRow) <= 2) return true
        return tappedRow > rows * 3 / 4
    }
}

/** Grid dimensions (0 = not measurable yet). */
data class TerminalGrid(val cols: Int, val rows: Int)

/** 0-based cell coordinate. */
data class GridCell(val row: Int, val col: Int)
