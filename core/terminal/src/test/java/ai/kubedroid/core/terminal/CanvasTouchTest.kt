package ai.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gate (native 120 FPS renderer): 0 ms single-tap dispatch, burst
 * frame coalescing, and smooth cell-accumulated wheel feeding — the
 * pure core behind `TerminalCanvasView` (no Robolectric on CI).
 */
class CanvasTouchTest {

    @Test
    fun `tap dispatches synchronously on up — no double-tap timer exists`() {
        val dispatch = TouchDispatch(slopPx = 8f, cellHeightPx = 16f)
        dispatch.down(100f, 100f)
        // The tap IS the return value of up(): there is no clock, no
        // pending-tap slot and no delayed callback to wait on — the
        // caller (TerminalCanvasView.onTouchEvent ACTION_UP) can send
        // the SGR click before this call returns. detectTapGestures
        // would still be holding the touch for its ~300 ms window.
        val tapped = dispatch.up()
        assertTrue(tapped)
    }

    @Test
    fun `jitter inside the slop circle is still one immediate tap`() {
        val dispatch = TouchDispatch(slopPx = 8f, cellHeightPx = 16f)
        dispatch.down(100f, 100f)
        dispatch.move(104f, 103f) // 5px wobble — inside slop
        dispatch.move(101f, 102f)
        assertTrue(dispatch.up())
    }

    @Test
    fun `leaving the slop circle suppresses the tap and earns wheel notches`() {
        val dispatch = TouchDispatch(slopPx = 8f, cellHeightPx = 16f)
        dispatch.down(100f, 100f)
        val notches = dispatch.move(100f, 60f) // 40px up > slop
        assertFalse(dispatch.up())
        // Natural direction (device bug 7): finger UP = wheel-down
        // notches for the SGR path (encodeWheelDown = \x1b[<65;…M).
        assertTrue(notches.isNotEmpty())
        assertTrue(notches.all { it.contains("<65;") })
    }

    @Test
    fun `frame coalescer collapses a burst into one scheduled frame`() {
        var scheduled = 0
        val coalescer = FrameCoalescer { scheduled++ }
        repeat(100) { coalescer.request() }
        assertEquals(1, scheduled)
        assertTrue(coalescer.isPending)
        coalescer.onFrame()
        assertFalse(coalescer.isPending)
        coalescer.request()
        assertEquals(2, scheduled)
    }

    @Test
    fun `velocity estimate smooths samples and resets`() {
        val estimate = VelocityEstimate(smoothing = 0.5f)
        // Exponential smoothing converges on a held velocity (0.5^n → 0).
        repeat(20) { estimate.sample(-1000f) } // finger up = negative
        assertEquals(-1000f, estimate.velocity, 0.01f)
        estimate.reset()
        assertEquals(0f, estimate.velocity, 0.01f)
        // Mixed samples converge toward the new direction — no NaN, no
        // framework stubs involved (compileSdk 37 removed them).
        estimate.sample(400f)
        assertTrue(estimate.velocity < 400f && estimate.velocity > 0f)
    }

    @Test
    fun `cell feed accumulates smoothly without losing distance`() {
        val feed = CellFeed(cellPx = 16f)
        // 0.6 + 0.6 cells = exactly one notch, remainder carried.
        assertEquals(0, feed.feed(9.6f))
        assertEquals(1, feed.feed(9.6f))
        // Sign-preserving: finger down -> negative cells (encoder maps
        // negative travel to wheel-UP, natural direction).
        assertEquals(-1, feed.feed(-32f))
        // Partial travel past the carried remainder stays carried (no loss).
        assertEquals(0, feed.feed(7.9f))
        val fresh = CellFeed(cellPx = 16f)
        assertEquals(3, fresh.feed(48f))
        assertEquals(0, fresh.feed(0f)) // zero travel is a no-op
        val broken = CellFeed(cellPx = 0f)
        assertEquals(0, broken.feed(100f)) // never divides by zero
    }

    @Test
    fun `touch dispatch rebuilds when grid rows change — wheel position never goes stale`() {
        // TerminalCanvasView caches TouchDispatch across gestures; a
        // viewport resize that changes only rows (rotation/fold) must
        // rebuild it too, or wheel notches keep the old row index.
        var dir: java.io.File? =
            java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null && !java.io.File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile
        }
        val root = dir ?: error("repo root (settings.gradle.kts) not found")
        val src = java.io.File(
            root,
            "core/terminal/src/main/java/ai/kubedroid/core/terminal/TerminalCanvasView.kt",
        ).readText()
        assertTrue("rows missing from the rebuild condition", src.contains("dispatchRows != rows"))
        assertTrue("rows missing from the rebuild update", src.contains("dispatchRows = rows"))
    }
}
