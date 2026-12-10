package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellRingTest {

    @Test
    fun `ring keeps at most capacity lines and evicts oldest first`() {
        val ring = ShellRing(capacity = 10)
        repeat(25) { ring.append("line-$it") }
        val snapshot = ring.snapshot.value
        assertEquals(10, snapshot.size)
        assertEquals("line-15", snapshot.first().text)
        assertEquals("line-24", snapshot.last().text)
        assertEquals(15, snapshot.first().id)
    }

    @Test
    fun `ids stay unique and monotonic across eviction`() {
        val ring = ShellRing(capacity = 3)
        repeat(10) { ring.append("x") }
        val ids = ring.snapshot.value.map { it.id }
        assertEquals(ids.distinct(), ids)
        assertEquals(ids.sorted(), ids)
    }

    @Test
    fun `overlong lines are clipped to the cap`() {
        val ring = ShellRing()
        ring.append("a".repeat(5_000))
        val line = ring.snapshot.value.single()
        assertTrue(line.text.length <= 2_001)
        assertTrue(line.text.endsWith("…"))
    }

    @Test
    fun `clear empties the snapshot`() {
        val ring = ShellRing()
        ring.append("one")
        ring.append("two")
        ring.clear()
        assertTrue(ring.snapshot.value.isEmpty())
        assertEquals(0, ring.size())
    }
}
