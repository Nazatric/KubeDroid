package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Gate: touch → SGR 1006 mouse encoding, including the clamped 1-based
 * coordinate contract and the zero-cell / NaN guards.
 */
class TouchInputTest {

    @Test
    fun `tap at origin is sgr 1006 press with 1-based coords`() {
        assertEquals("\u001b[<0;1;1M", TouchInput.encodeTap(0f, 0f, 24, 80))
    }

    @Test
    fun `release uses lowercase m suffix`() {
        assertEquals("\u001b[<0;1;1m", TouchInput.encodeRelease(0f, 0f, 24, 80))
        assertEquals("\u001b[<0;13;7m", TouchInput.encodeRelease(6f, 12f, 24, 80))
    }

    @Test
    fun `out-of-range coordinates clamp into the grid`() {
        // row 999 → last row (24 → 0-based 23 → SGR row 24); col -5 → 1
        assertEquals("\u001b[<0;1;24M", TouchInput.encodeTap(999f, -5f, 24, 80))
        // col 500 on an 80-col grid → 80
        assertEquals("\u001b[<0;80;1M", TouchInput.encodeTap(0f, 500f, 24, 80))
    }

    @Test
    fun `zero-cell terminal never emits a phantom tap`() {
        assertNull(TouchInput.encodeTap(0f, 0f, 0, 80))
        assertNull(TouchInput.encodeTap(0f, 0f, 24, 0))
        assertNull(TouchInput.encodeRelease(3f, 3f, 0, 0))
    }

    @Test
    fun `nan and infinite coordinates are rejected`() {
        assertNull(TouchInput.encodeTap(Float.NaN, 0f, 24, 80))
        assertNull(TouchInput.encodeTap(0f, Float.NaN, 24, 80))
        assertNull(TouchInput.encodeTap(Float.POSITIVE_INFINITY, 1f, 24, 80))
        assertNull(TouchInput.encodeRelease(Float.NEGATIVE_INFINITY, 1f, 24, 80))
    }

    @Test
    fun `wheel notches are sgr 64 and 65`() {
        assertEquals("\u001b[<64;1;1M", TouchInput.encodeWheelUp())
        assertEquals("\u001b[<65;1;1M", TouchInput.encodeWheelDown())
    }

    @Test
    fun `grid cell mapping is stable at the far corner`() {
        val last = TouchInput.encodeTap(23f, 79f, 24, 80)
        assertNotNull(last)
        assertEquals("\u001b[<0;80;24M", last)
    }
}
