package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadRateTest {

    @Test
    fun `first window produces no rate until it fills`() {
        val rate = DownloadRate(windowMs = 500)
        assertNull(rate.sample(bytes = 0, nowMs = 1_000))
        assertNull(rate.sample(bytes = 100_000, nowMs = 1_200))
        // Window fills at +500ms: (500_000 -0) bytes over500ms =1 MB/s.
        assertEquals(1_000_000L, rate.sample(bytes = 500_000, nowMs = 1_500))
    }

    @Test
    fun `rate uses the anchored window delta`() {
        val rate = DownloadRate(windowMs = 400)
        assertNull(rate.sample(1_000,0))
        val value = rate.sample(1_000 + 4 * 1024 * 1024,400)
        //4 MiB over400ms =10 MiB/s.
        assertEquals(10L * 1024 * 1024, value)
    }

    @Test
    fun `byte regression (download restart) re-anchors without a bogus rate`() {
        val rate = DownloadRate(windowMs = 500)
        assertNull(rate.sample(1_000_000,0))
        assertNull(rate.sample(50_000,600)) // resumed-from-zero restart
        assertNull(rate.sample(60_000,700)) // window refilling
        //20_000 bytes over the new500ms window =40_000 B/s.
        assertEquals(40_000L, rate.sample(70_000,1_100))
    }

    @Test
    fun `out-of-order timestamps do not produce negative rates`() {
        val rate = DownloadRate(windowMs = 500)
        assertNull(rate.sample(1_000,1_000))
        assertNull(rate.sample(2_000,500)) // clock jumped backwards → re-anchor
        assertNull(rate.sample(3_000,600)) // window refilling
        //2_000 bytes over500ms =4_000 B/s.
        assertEquals(4_000L, rate.sample(4_000,1_000))
    }
}
