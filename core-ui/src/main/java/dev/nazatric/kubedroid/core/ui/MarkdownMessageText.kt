package dev.nazatric.kubedroid.core.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalClipboardManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MarkdownMessageText(markdown: String, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    val blocks = remember(markdown) { MarkdownBlockParser.parse(markdown) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MarkdownBlock.Paragraph -> Text(
                    inlineMarkdown(block.text, colors),
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                )
                is MarkdownBlock.Heading -> Text(
                    inlineMarkdown(block.text, colors),
                    color = colors.textPrimary,
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                )
                is MarkdownBlock.BulletList -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.items.forEach { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                            Box(Modifier.padding(top = 9.dp).size(5.dp).clip(CircleShape).background(colors.textMuted))
                            Text(inlineMarkdown(item, colors), color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                is MarkdownBlock.NumberedList -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.items.forEachIndexed { itemIndex, item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                            Text("${itemIndex + 1}.", color = colors.textSecondary, style = MaterialTheme.typography.bodyLarge)
                            Text(inlineMarkdown(item, colors), color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                is MarkdownBlock.CodeBlock -> MarkdownCodeBlock(block.language, block.code)
            }
        }
    }
}

@Composable
private fun MarkdownCodeBlock(language: String?, code: String) {
    val colors = WorkspaceThemeColors
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copied by remember(code) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(colors.surfaceLow, WorkspaceShapes.panel)
            .clip(WorkspaceShapes.panel).borderSubtle(colors)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(language?.ifBlank { null } ?: "Code", Modifier.weight(1f), color = colors.textMuted, style = MaterialTheme.typography.labelMedium)
            Surface(
                Modifier.size(48.dp).tactileClickable {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                    scope.launch { delay(1_000); copied = false }
                },
                color = colors.surfaceRaised,
                shape = WorkspaceShapes.panel,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    WorkspaceIconView(if (copied) WorkspaceIcons.Check else WorkspaceIcons.Copy, if (copied) "Copied" else "Copy", size = 20.dp)
                }
            }
        }
        Text(
            CodeSyntaxHighlighter.highlight(code, language, colors),
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            color = colors.textPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
    }
}

private fun Modifier.borderSubtle(colors: WorkspaceColors) =
    androidx.compose.foundation.border(1.dp, colors.borderSubtle, WorkspaceShapes.panel)

private fun inlineMarkdown(text: String, colors: WorkspaceColors): AnnotatedString {
    val tokens = Regex("\\*\\*[^*]+\\*\\*|\\*[^*]+\\*|`[^`]+`")
    return buildAnnotatedString {
        var cursor = 0
        tokens.findAll(text).forEach { match ->
            append(text.substring(cursor, match.range.first))
            val token = match.value
            when {
                token.startsWith("**") -> pushStyle(SpanStyle(fontWeight = FontWeight.Bold)).also {
                    append(token.removePrefix("**").removeSuffix("**")); pop()
                }
                token.startsWith("*") -> pushStyle(SpanStyle(fontStyle = FontStyle.Italic)).also {
                    append(token.removePrefix("*").removeSuffix("*")); pop()
                }
                else -> pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = colors.surfaceRaised)).also {
                    append(token.removePrefix("`").removeSuffix("`").let { " $it " }); pop()
                }
            }
            cursor = match.range.last + 1
        }
        append(text.substring(cursor))
    }
}
