package ai.kubedroid.core.terminal

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Zero-scanline geometry (device 00:05–00:11: grey lines between every
 * row on the 120Hz OLED). Fractional cell heights rasterize each
 * drawRect independently — the background helpers must guarantee
 * continuous coverage between adjacent rows and runs.
 */
class TerminalLayoutCoverageTest {

    @Test
    fun `adjacent row backgrounds always overlap by at least half a pixel`() {
        val heights = listOf(7.5f, 8.4f, 12.7f, 8f, 19.9f, 6.25f)
        for (height in heights) {
            for (row in 0 until 60) {
                val top = TerminalLayout.bgTop(row, height)
                val bottom = top + TerminalLayout.bgHeight(height)
                val nextTop = TerminalLayout.bgTop(row + 1, height)
                val overlap = bottom - nextTop
                assertTrue(
                    "h=$height row=$row overlap=$overlap",
                    overlap >= 0.5f,
                )
            }
        }
    }

    @Test
    fun `adjacent run backgrounds always overlap across columns`() {
        val widths = listOf(7.2f, 8.9f, 12.35f, 8f)
        for (width in widths) {
            for (cells in 1..40) {
                val left = cells * width
                val right = left + TerminalLayout.bgWidth(1, width)
                val nextLeft = (cells + 1) * width
                val overlap = right - nextLeft
                assertTrue("w=$width cells=$cells overlap=$overlap", overlap >= 0.5f)
            }
        }
    }

    @Test
    fun `coverage helpers never shrink below the raw cell`() {
        val height = 8.4f
        assertTrue(TerminalLayout.bgHeight(height) > height)
        assertTrue(TerminalLayout.bgWidth(3, 7.7f) > 3 * 7.7f)
        // Text origin and background origin share one coordinate system.
        assertTrue(TerminalLayout.bgTop(4, height) == 4 * height)
    }
}
