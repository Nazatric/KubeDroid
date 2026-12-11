package ai.kubedroid.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {

    @Test
    fun bytes_formatsEveryUnit() {
        assertEquals("0 B", Format.bytes(0))
        assertEquals("512 B", Format.bytes(512))
        assertEquals("1 KB", Format.bytes(1024))
        assertEquals("1.5 KB", Format.bytes(1536))
        assertEquals("1 MB", Format.bytes(1024L * 1024))
        assertEquals("1.5 MB", Format.bytes(1024L * 1024 + 512L * 1024))
        assertEquals("3 GB", Format.bytes(1024L * 1024 * 1024 * 3))
        assertEquals("2 TB", Format.bytes(1024L * 1024 * 1024 * 1024 * 2))
    }

    @Test
    fun bytes_roundsToNearestTenth() {
        assertEquals("1.5 KB", Format.bytes(1536)) // exactly 1.5
        assertEquals("1.5 KB", Format.bytes(1587)) // 1.5498 -> 1.5
        assertEquals("2 KB", Format.bytes(2047)) // 1.999 -> 2
    }

    @Test
    fun bytes_rejectsNegative() {
        assertEquals("unknown", Format.bytes(-1))
    }

    @Test
    fun duration_scalesDown() {
        assertEquals("0s", Format.duration(0))
        assertEquals("45s", Format.duration(45_000))
        assertEquals("1m 30s", Format.duration(90_000))
        assertEquals("1h 0m", Format.duration(3_600_000))
        assertEquals("1d 1h", Format.duration(90_000_000))
        assertEquals("unknown", Format.duration(-5))
    }

    @Test
    fun rate_formatsTransferSpeeds() {
        assertEquals("0 B/s", Format.rate(0))
        assertEquals("850 B/s", Format.rate(850))
        assertEquals("1.5 KB/s", Format.rate(1536))
        assertEquals("8.4 MB/s", Format.rate(8_766_464))
        assertEquals("2 GB/s", Format.rate(2L * 1024 * 1024 * 1024))
        assertEquals("unknown", Format.rate(-1))
    }

    @Test
    fun clock_formatsStageTimersAsMinutesSeconds() {
        assertEquals("00:00", Format.clock(0))
        assertEquals("00:45", Format.clock(45_000))
        assertEquals("07:05", Format.clock(425_000))
        assertEquals("105:03", Format.clock(6_303_000))
        assertEquals("00:00", Format.clock(-5))
    }
}
