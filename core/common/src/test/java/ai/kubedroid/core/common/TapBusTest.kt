package ai.kubedroid.core.common

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2 contract: the MCP input tools broadcast tap coordinates and the
 * Live preview renders an animated indicator — only click-family
 * actions produce a tap point.
 */
class TapBusTest {

    @Test
    fun `broadcast delivers coordinates to a subscriber`() = runTest {
        val received = mutableListOf<TapBus.TapEvent>()
        val collector = launch {
            TapBus.events.collect { received += it }
        }
        runCurrent() // the subscriber must be registered BEFORE the tap
        TapBus.broadcast(12, 34, "apk_tap")
        runCurrent()
        assertEquals(listOf(TapBus.TapEvent(12, 34, "apk_tap")), received)
        collector.cancel()
    }

    @Test
    fun `collector can await the first tap`() = runTest {
        // Subscribe FIRST — a replay-0 SharedFlow drops taps emitted
        // with no live subscriber, so the awaiter must be waiting.
        val pending = async { TapBus.events.first() }
        runCurrent()
        TapBus.broadcast(7, 9, "linux_gui_input")
        runCurrent()
        assertEquals(TapBus.TapEvent(7, 9, "linux_gui_input"), pending.await())
    }

    @Test
    fun `only click family actions are taps`() {
        assertTrue(TapBus.tapAction("click"))
        assertTrue(TapBus.tapAction("rightclick"))
        assertTrue(TapBus.tapAction("dblclick"))
        assertTrue(TapBus.tapAction("tap"))
        assertFalse(TapBus.tapAction("move"))
        assertFalse(TapBus.tapAction("drag"))
        assertFalse(TapBus.tapAction("type"))
        assertFalse(TapBus.tapAction("key"))
        assertFalse(TapBus.tapAction(null))
        assertFalse(TapBus.tapAction(""))
    }

    @Test
    fun `emitting without subscribers never throws`() = runTest {
        // The tools may fire before the preview sheet ever opens —
        // tryEmit into a replay-0 flow must never crash the handler.
        TapBus.broadcast(1, 1, "apk_tap")
        advanceUntilIdle()
    }
}
