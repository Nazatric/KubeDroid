package ai.kubedroid.feature.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase B feed pieces: fence splitting (code gets a real block with a
 * language label + copy), the collapsed tool-timeline summary and
 * duration formats, and the generic syntax colouring.
 */
class FeedSegmentsTest {

    @Test
    fun `prose without fences stays one segment`() {
        val parts = splitFences("hello **world**\nsecond line")
        assertEquals(1, parts.size)
        val prose = parts[0] as FeedSegment.Prose
        assertTrue(prose.text.contains("hello **world**"))
    }

    @Test
    fun `fenced block splits out with language and body`() {
        val md = """
            Before
            ```kotlin
            val x = 1
            ```
            After
        """.trimIndent()
        val parts = splitFences(md)
        assertEquals(3, parts.size)
        assertTrue(parts[0] is FeedSegment.Prose)
        val code = parts[1] as FeedSegment.Code
        assertEquals("kotlin", code.lang)
        assertEquals("val x = 1", code.code)
        assertTrue(parts[2] is FeedSegment.Prose)
    }

    @Test
    fun `unclosed fence at end of message still becomes code`() {
        val md = "text\n```\ntrail"
        val parts = splitFences(md)
        assertEquals(2, parts.size)
        val code = parts[1] as FeedSegment.Code
        assertEquals("", code.lang)
        assertEquals("trail", code.code)
    }

    @Test
    fun `tool summary prefers the command field`() {
        val summary = toolSummary("""{"command":"npm test","cwd":"/workspace"}""")
        assertEquals("npm test", summary)
    }

    @Test
    fun `tool summary falls back to trimmed json and caps length`() {
        val summary = toolSummary("""{"file_path":"/workspace/very/long/path/kotlin.kt"}""")
        assertTrue(summary.isNotBlank())
        assertTrue(summary.length <= 80)
    }

    @Test
    fun `duration formats as ms below one second`() {
        assertEquals("420ms", formatDuration(420))
        assertEquals("1.4s", formatDuration(1_400))
    }

    @Test
    fun `highlight colours strings comments and numbers`() {
        val src = "// note\nval s = \"text\" + 42"
        val styled = highlightCode(src)
        assertTrue("comment/string/number spans expected", styled.spanStyles.isNotEmpty())
        val plain = highlightCode("plainidentifier")
        assertTrue(plain.spanStyles.isEmpty())
    }
}
