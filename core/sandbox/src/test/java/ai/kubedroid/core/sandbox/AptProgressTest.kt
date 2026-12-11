package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AptProgressTest {

    private val simulation = """
        NOTE: This is only a simulation!
        Inst python3 (3.12.3-0ubuntu2 arm64)
        Inst python3.12 (3.12.3-0ubuntu2 arm64)
        Inst git (1:2.43.0-1ubuntu7 arm64)
        Conf python3 (3.12.3-0ubuntu2 arm64)
    """.trimIndent()

    @Test
    fun `simulateTotal counts Inst lines from the dry run`() {
        assertEquals(3, AptProgress.simulateTotal(simulation))
    }

    @Test
    fun `simulateTotal ignores unrelated output`() {
        assertEquals(0, AptProgress.simulateTotal("Reading package lists...\nDone\n"))
    }

    @Test
    fun `parser walks through download unpack configure phases`() {
        val parser = AptProgress.Parser(total = 3)

        val get = parser.onLine("Get:1 http://archive.ubuntu.com noble/main arm64 python3 [50 kB]")
        assertEquals(1, get!!.current)
        assertEquals("downloading", get.phase)
        parser.onLine("Get:2 http://archive.ubuntu.com noble/main arm64 python3.12 [50 kB]")
        val unpack = parser.onLine("Unpacking python3 (3.12.3-0ubuntu2) ...")
        // High-water mark:2 fetched,1 unpacked → the bar stays at2 and
        // flips to the unpacking phase (counters never sum or regress).
        assertEquals(2, unpack!!.current)
        assertEquals("unpacking", unpack.phase)
        val setup = parser.onLine("Setting up python3 (3.12.3-0ubuntu2) ...")
        assertEquals(2, setup!!.current)
        assertEquals("configuring", setup.phase)
        // Remaining packages unpack, then configure → the bar completes.
        parser.onLine("Unpacking python3.12 (3.12.3-0ubuntu2) ...")
        parser.onLine("Unpacking git (1:2.43.0-1ubuntu7) ...")
        parser.onLine("Setting up python3.12 (3.12.3-0ubuntu2) ...")
        val done = parser.onLine("Setting up git (1:2.43.0-1ubuntu7) ...")
        assertEquals(3, done!!.current)
        assertEquals("configuring", done.phase)
        assertEquals(1f, done.fraction, 0.001f)
    }

    @Test
    fun `progress is monotonic when configure lags behind unpack`() {
        val parser = AptProgress.Parser(total = 3)
        repeat(3) { parser.onLine("Unpacking pkg$it (1.0) ...") }
        val configured = parser.onLine("Setting up pkg0 (1.0) ...")
        // Only1 configured but3 unpacked — the bar must not go backwards.
        assertEquals(3, configured!!.current)
        assertEquals("configuring", configured.phase)
    }

    @Test
    fun `non-progress lines return null`() {
        val parser = AptProgress.Parser(total = 3)
        assertNull(parser.onLine("Reading package lists..."))
        assertNull(parser.onLine("W: Failed to fetch http://example 404"))
    }

    @Test
    fun `unknown total yields no snapshots`() {
        val parser = AptProgress.Parser(total = 0)
        assertNull(parser.onLine("Get:1 http://archive.ubuntu.com noble arm64 python3 [50 kB]"))
    }

    @Test
    fun `current is clamped to the dry-run total`() {
        val parser = AptProgress.Parser(total = 2)
        repeat(5) { parser.onLine("Get:$it http://archive.ubuntu.com noble arm64 pkg [1 kB]") }
        val snapshot = parser.onLine("Unpacking pkg (1.0) ...")
        assertEquals(2, snapshot!!.current)
        assertEquals(2, snapshot.total)
    }
}
