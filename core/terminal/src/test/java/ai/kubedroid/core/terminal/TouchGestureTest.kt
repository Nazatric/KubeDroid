package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device P0 gate - real-touch click + scroll inside OpenCode:
 *  - a single tap at pixel (x, y) emits the EXACT 1-based SGR-1006
 *    press + release (\u001b [ <0;col;rowM then m) with zero delay;
 *  - a vertical drag past ~8 dp slop earns positioned wheel notches at
 *    half-cell increments (NATURAL direction, device bug 7: finger UP
 *    = \u001b [ <65;col;rowM wheel-down, finger DOWN = \u001b [ <64;col;rowM
 *    wheel-up) at the cell under the finger.
 * \u001b = kotlin unicode escape for the terminal control character.
 */
class TouchGestureTest {

    private val cellW = 10f
    private val cellH = 20f
    private val cols = 80
    private val rows = 24

    private fun dispatch() = TouchDispatch(
        slopPx = 8f,
        cellHeightPx = cellH,
        cellWidthPx = cellW,
        cols = cols,
        rows = rows,
    )

    @Test
    fun `single tap at a pixel emits exact sgr press and release`() {
        // Pixel (35, 45) -> col=floor(35/10)=3 -> 1-based 4,
        //               row=floor(45/20)=2 -> 1-based 3.
        val d = dispatch()
        d.down(35f, 45f)
        assertTrue("tap must dispatch synchronously on up", d.up())

        val cell = TerminalLayout.cellAt(
            x = 35f,
            y = 45f,
            cellWidthPx = cellW,
            cellHeightPx = cellH,
            cols = cols,
            rows = rows,
        )!!
        val press = TouchInput.encodeTap(cell.row.toFloat(), cell.col.toFloat(), rows, cols)
        val release = TouchInput.encodeRelease(cell.row.toFloat(), cell.col.toFloat(), rows, cols)
        assertEquals("\u001b[<0;4;3M", press)
        assertEquals("\u001b[<0;4;3m", release)
    }

    @Test
    fun `vertical drag past slop earns positioned natural wheel down and up`() {
        val d = dispatch()
        d.down(35f, 100f) // cell col4 / row6 (1-based)

        // Below slop: no notches yet.
        assertTrue(d.move(35f, 96f).isEmpty())

        // Finger UP (natural scroll = wheel-DOWN, device bug 7): delta
        // +28 at half-cell threshold (10px) -> TWO wheel-down notches at
        // the cell under the finger (y=72 -> row4, col4).
        val up = d.move(35f, 72f)
        assertEquals(listOf("\u001b[<65;4;4M", "\u001b[<65;4;4M"), up)

        // Finger DOWN from there: -28 -> two wheel-UP notches at y=100 -> row6.
        val down = d.move(35f, 100f)
        assertEquals(listOf("\u001b[<64;4;6M", "\u001b[<64;4;6M"), down)

        // After the gesture the touch is no longer a tap.
        assertFalse(d.up())
    }

    @Test
    fun `legacy dispatch without grid metrics keeps the origin cell`() {
        val d = TouchDispatch(slopPx = 8f, cellHeightPx = cellH)
        d.down(50f, 100f)
        val notches = d.move(50f, 60f) // finger up -40px -> 4 half-cell notches
        // Natural direction: finger UP -> wheel-down (65).
        assertEquals(
            listOf(
                "\u001b[<65;1;1M", "\u001b[<65;1;1M",
                "\u001b[<65;1;1M", "\u001b[<65;1;1M",
            ),
            notches,
        )
    }

    @Test
    fun `wheel encoders clamp non-positive coordinates to the origin cell`() {
        assertEquals("\u001b[<64;1;1M", TouchInput.encodeWheelUp(0, 0))
        assertEquals("\u001b[<65;1;1M", TouchInput.encodeWheelDown(-3, -9))
        assertEquals("\u001b[<64;80;24M", TouchInput.encodeWheelUp(80, 24))
    }
}
