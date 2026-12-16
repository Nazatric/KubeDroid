package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gate: swipe accumulator → wheel notches + tap-slop disambiguation. */
class SwipeWheelEncoderTest {

    private fun encoder(cellHeight: Float = 20f, slop: Float = 16f) =
        SwipeWheelEncoder(slopPx = slop, cellHeightPx = cellHeight)

    @Test
    fun `movement inside the slop circle is a tap, not a swipe`() {
        val e = encoder()
        e.onTouchDown(100f, 100f)
        assertTrue(e.onTouchMove(105f, 110f).isEmpty())
        assertEquals("tap", e.onTouchUp())
    }

    @Test
    fun `a stationary touch still reports tap`() {
        val e = encoder()
        e.onTouchDown(50f, 50f)
        assertEquals("tap", e.onTouchUp())
    }

    @Test
    fun `leaving the slop circle starts a swipe and suppresses the tap`() {
        val e = encoder()
        e.onTouchDown(100f, 100f)
        e.onTouchMove(140f, 100f) // 40px > 16px slop
        assertNull(e.onTouchUp())
    }

    @Test
    fun `finger-up swipe emits natural wheel-down notches at half-cell steps`() {
        val e = encoder(cellHeight = 20f, slop = 16f)
        e.onTouchDown(0f, 100f)
        val notches = e.onTouchMove(0f, 0f) // finger up 100px -> 10 half-cells
        assertEquals(10, notches.size)
        // Natural mobile direction (device bug 7): finger UP = wheel-down.
        assertTrue(notches.all { it == "\u001b[<65;1;1M" })
        assertNull(e.onTouchUp())
    }

    @Test
    fun `finger-down swipe emits wheel-up notches at half-cell steps`() {
        val e = encoder(cellHeight = 20f, slop = 16f)
        e.onTouchDown(0f, 0f)
        val notches = e.onTouchMove(0f, 60f) // finger down 60px -> 6 half-cells
        assertEquals(6, notches.size)
        assertTrue(notches.all { it == "\u001b[<64;1;1M" })
    }

    @Test
    fun `partial cells accumulate across moves until the next notch`() {
        val e = encoder(cellHeight = 20f, slop = 16f)
        e.onTouchDown(0f, 100f)
        // 15px from down-point: inside the 16px slop -> no notches yet
        assertTrue(e.onTouchMove(0f, 85f).isEmpty())
        // Break the slop circle: the whole 40px of travel counts ->
        // half-cell threshold (10px) = 4 wheel-down notches (finger up)
        assertEquals(4, e.onTouchMove(0f, 60f).size)
        // +10px more -> exactly one half-cell -> one notch
        assertEquals(1, e.onTouchMove(0f, 50f).size)
        // +10px more -> one more notch (no distance is ever lost)
        assertEquals(1, e.onTouchMove(0f, 40f).size)
    }

    @Test
    fun `moves before touch-down are ignored`() {
        val e = encoder()
        assertTrue(e.onTouchMove(0f, 0f).isEmpty())
        assertNull(e.onTouchUp())
    }
}
