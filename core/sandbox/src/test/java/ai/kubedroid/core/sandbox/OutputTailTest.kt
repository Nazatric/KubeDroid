package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputTailTest {

    @Test
    fun `keeps only the last non-empty lines up to the limit`() {
        val text = (1..40).joinToString("\n") { "line $it" }
        val tail = OutputTail.render(text)
        val lines = tail.lines()
        assertEquals(OutputTail.LIMIT, lines.size)
        assertEquals("line 26", lines.first())
        assertEquals("line 40", lines.last())
    }

    @Test
    fun `skips blank lines instead of letting them evict content`() {
        val text = "first\n\n\nsecond\n   \nthird\n"
        assertEquals("first\nsecond\nthird", OutputTail.render(text))
    }

    @Test
    fun `short output is returned whole and trimmed`() {
        assertEquals("only line", OutputTail.render("  only line  \n"))
        assertEquals("", OutputTail.render("\n\n   \n"))
    }

    @Test
    fun `custom limit is honoured`() {
        val text = "a\nb\nc\nd"
        assertEquals("c\nd", OutputTail.render(text, limit = 2))
    }

    @Test
    fun `real npm-style failure keeps the diagnostic end`() {
        val text = buildString {
            repeat(50) { appendLine("npm sill idealTree $it") }
            appendLine("npm error code EACCES")
            appendLine("npm error path /usr/local/lib/node_modules")
        }
        val tail = OutputTail.render(text)
        assertTrue(tail.endsWith("npm error path /usr/local/lib/node_modules"))
        assertTrue(tail.contains("npm error code EACCES"))
        // The earliest lines fell out of the window…
        assertTrue("idealTree 0" !in tail)
        // …while the last verbose line still made the cut.
        assertTrue("idealTree 49" in tail)
    }

    @Test
    fun `ring keeps the last limit non-empty lines as they stream`() {
        val ring = OutputTail.Ring()
        repeat(100) { ring.offer("line $it") }
        ring.offer("")
        ring.offer("   ")
        val lines = ring.render().lines()
        assertEquals(OutputTail.LIMIT, lines.size)
        assertEquals("line 85", lines.first())
        assertEquals("line 99", lines.last())
    }

    @Test
    fun `ring renders short streams whole and clips oversized lines`() {
        val ring = OutputTail.Ring()
        ring.offer("first")
        ring.offer("second")
        assertEquals("first\nsecond", ring.render())

        val big = OutputTail.Ring()
        big.offer("x".repeat(1_000))
        assertEquals(240, big.render().length)
    }
}
