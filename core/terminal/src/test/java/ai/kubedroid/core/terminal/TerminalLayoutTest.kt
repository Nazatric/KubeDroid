package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Gate: renderer grid/cell mapping guards (zero-cell, NaN, clamping). */
class TerminalLayoutTest {

    @Test
    fun `grid divides the viewport into whole cells`() {
        val grid = TerminalLayout.gridFor(widthPx = 800f, heightPx = 480f, cellWidthPx = 10f, cellHeightPx = 20f)
        assertEquals(80, grid.cols)
        assertEquals(24, grid.rows)
    }

    @Test
    fun `zero-cell and non-finite viewports never go negative`() {
        assertEquals(TerminalGrid(0, 0), TerminalLayout.gridFor(800f, 480f, 0f, 20f))
        assertEquals(TerminalGrid(0, 0), TerminalLayout.gridFor(800f, 480f, 10f, -1f))
        assertEquals(TerminalGrid(0, 0), TerminalLayout.gridFor(Float.NaN, 480f, 10f, 20f))
        assertEquals(TerminalGrid(0, 0), TerminalLayout.gridFor(Float.POSITIVE_INFINITY, 480f, 10f, 20f))
    }

    @Test
    fun `cellAt maps the origin and the far corner`() {
        val cell = TerminalLayout.cellAt(0f, 0f, 10f, 20f, 80, 24)
        assertEquals(GridCell(0, 0), cell)
        val corner = TerminalLayout.cellAt(799f, 479f, 10f, 20f, 80, 24)
        assertEquals(GridCell(23, 79), corner)
    }

    @Test
    fun `cellAt clamps out-of-range touches into the grid`() {
        assertEquals(GridCell(23, 79), TerminalLayout.cellAt(99_999f, 99_999f, 10f, 20f, 80, 24))
        assertEquals(GridCell(0, 0), TerminalLayout.cellAt(-50f, -50f, 10f, 20f, 80, 24))
    }

    @Test
    fun `cellAt rejects nan inf and empty grids`() {
        assertNull(TerminalLayout.cellAt(Float.NaN, 10f, 10f, 20f, 80, 24))
        assertNull(TerminalLayout.cellAt(10f, Float.NEGATIVE_INFINITY, 10f, 20f, 80, 24))
        assertNull(TerminalLayout.cellAt(10f, 10f, 10f, 20f, 0, 24))
        assertNull(TerminalLayout.cellAt(10f, 10f, 10f, 20f, 80, 0))
        assertNull(TerminalLayout.cellAt(10f, 10f, 0f, 0f, 80, 24))
    }

    @Test
    fun `scroll offset clamps to the scrollback bounds`() {
        assertEquals(0, TerminalLayout.clampScroll(-5, 100))
        assertEquals(100, TerminalLayout.clampScroll(500, 100))
        assertEquals(42, TerminalLayout.clampScroll(42, 100))
        assertEquals(0, TerminalLayout.clampScroll(10, -3))
    }

    @Test
    fun `font clamp keeps pinch zoom inside 8 to 20sp`() {
        assertEquals(8f, TerminalLayout.clampFontSp(2f))
        assertEquals(20f, TerminalLayout.clampFontSp(64f))
        assertEquals(14f, TerminalLayout.clampFontSp(Float.NaN))
        assertEquals(12.5f, TerminalLayout.clampFontSp(12.5f))
    }
}
