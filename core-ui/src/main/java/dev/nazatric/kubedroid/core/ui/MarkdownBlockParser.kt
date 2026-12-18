package dev.nazatric.kubedroid.core.ui

sealed interface MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
    data class NumberedList(val items: List<String>) : MarkdownBlock
    data class CodeBlock(val language: String?, val code: String) : MarkdownBlock
}

/** Small streaming-safe block parser for the Markdown shapes used in chat replies. */
object MarkdownBlockParser {
    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        val paragraph = mutableListOf<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += MarkdownBlock.Paragraph(paragraph.joinToString(" ").trim())
                paragraph.clear()
            }
        }
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            val trimmed = line.trim()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                flushParagraph()
                val fence = trimmed.take(3)
                val language = trimmed.drop(3).trim().takeIf(String::isNotBlank)
                val code = mutableListOf<String>()
                index++
                while (index < lines.size && !lines[index].trimStart().startsWith(fence)) {
                    code += lines[index]
                    index++
                }
                if (index < lines.size) index++
                blocks += MarkdownBlock.CodeBlock(language, code.joinToString("\n"))
                continue
            }
            val heading = HEADING.matchEntire(trimmed)
            if (heading != null) {
                flushParagraph()
                blocks += MarkdownBlock.Heading(heading.groupValues[1].length, heading.groupValues[2].trim())
                index++
                continue
            }
            if (trimmed.isEmpty()) {
                flushParagraph()
                index++
                continue
            }
            if (BULLET.matches(trimmed)) {
                flushParagraph()
                val items = mutableListOf<String>()
                while (index < lines.size && BULLET.matches(lines[index].trim())) {
                    items += BULLET.matchEntire(lines[index].trim())!!.groupValues[1]
                    index++
                }
                blocks += MarkdownBlock.BulletList(items)
                continue
            }
            if (NUMBERED.matches(trimmed)) {
                flushParagraph()
                val items = mutableListOf<String>()
                while (index < lines.size && NUMBERED.matches(lines[index].trim())) {
                    items += NUMBERED.matchEntire(lines[index].trim())!!.groupValues[1]
                    index++
                }
                blocks += MarkdownBlock.NumberedList(items)
                continue
            }
            paragraph += trimmed
            index++
        }
        flushParagraph()
        return blocks
    }

    private val HEADING = Regex("^(#{1,3})\\s+(.+)$")
    private val BULLET = Regex("^[-*+]\\s+(.+)$")
    private val NUMBERED = Regex("^\\d+[.)]\\s+(.+)$")
}
