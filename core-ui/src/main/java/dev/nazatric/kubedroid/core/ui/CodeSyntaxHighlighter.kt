package dev.nazatric.kubedroid.core.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

/** Lightweight syntax coloring shared by project editing and chat code blocks. */
object CodeSyntaxHighlighter {
    private val tokenPattern = Regex("//[^\\n]*|#[^\\n]*|\"(?:\\\\.|[^\"])*\"|'(?:\\\\.|[^'])*'|\\b\\d+(?:\\.\\d+)?\\b|\\b(?:class|fun|val|var|return|if|else|when|for|while|import|package|object|interface|data|suspend|private|public|const|true|false|null|def|async|await|function|let|const|export|from|as|echo|fi|then|do|done)\\b")

    fun highlight(code: String, language: String?, colors: WorkspaceColors): AnnotatedString {
        val normalized = language.orEmpty().lowercase()
        return buildAnnotatedString {
            var cursor = 0
            tokenPattern.findAll(code).forEach { match ->
                append(code.substring(cursor, match.range.first))
                val token = match.value
                val color = when {
                    token.startsWith("//") || token.startsWith("#") -> colors.textMuted
                    token.startsWith('"') || token.startsWith('\'') -> colors.success
                    token.firstOrNull()?.isDigit() == true -> colors.info
                    normalized in setOf("kotlin", "kt", "java", "bash", "sh", "shell", "json", "python", "py") -> colors.accent
                    else -> colors.textPrimary
                }
                withStyle(SpanStyle(color = color)) { append(token) }
                cursor = match.range.last + 1
            }
            append(code.substring(cursor))
        }
    }
}
