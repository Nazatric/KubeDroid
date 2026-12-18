package dev.nazatric.kubedroid.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownBlockParserTest {
    @Test
    fun parsesHeadingsInlineMarksListsAndLanguageCodeBlocks() {
        val blocks = MarkdownBlockParser.parse(
            """# Title

A **bold** and *soft* word with `inline` code.

- First
- Second

1. One
2. Two

```kotlin
val answer = 42
```""",
        )
        assertEquals(MarkdownBlock.Heading(1, "Title"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("A **bold** and *soft* word with `inline` code."), blocks[1])
        assertEquals(MarkdownBlock.BulletList(listOf("First", "Second")), blocks[2])
        assertEquals(MarkdownBlock.NumberedList(listOf("One", "Two")), blocks[3])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val answer = 42"), blocks[4])
    }

    @Test
    fun unfinishedStreamingFenceKeepsAllCodeAndDoesNotThrow() {
        val blocks = MarkdownBlockParser.parse("Before\n\n```bash\necho ready\nstill loading")
        assertEquals(MarkdownBlock.Paragraph("Before"), blocks.first())
        assertEquals(MarkdownBlock.CodeBlock("bash", "echo ready\nstill loading"), blocks.last())
        assertTrue(blocks.size == 2)
    }

    @Test
    fun supportsSecondAndThirdLevelHeadingsAndTildeFences() {
        assertEquals(
            listOf(MarkdownBlock.Heading(2, "Sub"), MarkdownBlock.Heading(3, "Small"), MarkdownBlock.CodeBlock(null, "plain")),
            MarkdownBlockParser.parse("## Sub\n### Small\n~~~\nplain\n~~~"),
        )
    }
}
