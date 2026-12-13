package ai.kubedroid.feature.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import ai.kubedroid.core.agentbridge.AgentEvent
import ai.kubedroid.core.design.R as DesignR
import com.mikepenz.markdown.m3.Markdown

/**
 * Streaming feed: stable keys per row, `derivedStateOf` auto-scroll (120 FPS
 * discipline), monospace markdown via the multiplatform renderer (zero
 * WebViews), thinking accordions, tool execution cards, and error cards
 * with a working Retry.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatFeed(
    items: List<FeedItem>,
    onRetry: () -> Unit,
    onToggleThinking: (String) -> Unit,
    modifier: Modifier = Modifier,
    // P2 B2: hoisted so the composer's floating scroll-to-bottom can
    // drive the SAME list state.
    listState: LazyListState = rememberLazyListState(),
) {
    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(items.size, lastTextOf(items)) {
        if (atBottom && items.isNotEmpty()) {
            listState.animateScrollToItem(items.lastIndex)
        }
    }
    LazyColumn(
        state = listState,
        // P0-2: full-bleed dark stage — the feed owns the space above the
        // composer with NO side border lines.
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF000000)),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 12.dp,
            vertical = 8.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items = items, key = { it.key }) { item ->
            when (item) {
                is UserMessage -> UserMessageRow(item)
                is AssistantMessage -> AssistantMessageRow(item, onToggleThinking)
                is ErrorCard -> ErrorRow(item, onRetry)
                is StreamStatus -> StreamStatusRow(item)
            }
        }
    }
}

private fun lastTextOf(items: List<FeedItem>): String =
    (items.lastOrNull() as? AssistantMessage)?.text?.takeLast(24) ?: ""

@Composable
private fun UserMessageRow(item: UserMessage) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ),
            shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(text = item.text, style = MaterialTheme.typography.bodyMedium)
                for (name in item.attachmentNames) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AssistantMessageRow(
    item: AssistantMessage,
    onToggleThinking: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (item.thinking.isNotEmpty()) {
            ThinkingAccordion(item, onToggleThinking)
        }
        if (item.text.isNotEmpty()) {
            FeedMarkdown(content = item.text)
        }
        for (tool in item.tools) {
            ToolCardRow(tool)
        }
        if (item.inputTokens != null || item.costUsd != null) {
            Text(
                text = buildString {
                    item.inputTokens?.let { append("in ").append(it) }
                    item.outputTokens?.let { append("  out ").append(it) }
                    item.costUsd?.let { append("  $").append("%.4f".format(it)) }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!item.done && item.text.isEmpty() && item.tools.isEmpty() && item.thinking.isEmpty()) {
            LinearWavyProgressIndicator(
                progress = { 0.65f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ThinkingAccordion(item: AssistantMessage, onToggle: (String) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.thinking_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onToggle(item.key) }) {
                    Text(
                        text = if (item.thinkingExpanded) {
                            stringResource(R.string.thinking_hide)
                        } else {
                            stringResource(R.string.thinking_show)
                        },
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            if (item.thinkingExpanded) {
                Text(
                    text = item.thinking,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Phase B tool timeline: ONE compact line —
 * `▸ bash · npm test · 0.4s` — that expands in place to the input and
 * output on tap. No more multi-line tool walls in the stream.
 */
@Composable
private fun ToolCardRow(tool: ToolCard) {
    var expanded by remember(tool.id) { mutableStateOf(false) }
    val statusIcon = when (tool.status) {
        AgentEvent.ToolCall.Status.RUNNING -> DesignR.drawable.circle_dashed
        AgentEvent.ToolCall.Status.OK -> DesignR.drawable.check
        AgentEvent.ToolCall.Status.ERROR -> DesignR.drawable.triangle_alert
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Icon(
                    painter = painterResource(statusIcon),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (tool.isError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Icon(
                    painter = painterResource(DesignR.drawable.chevron_right),
                    contentDescription = null,
                    modifier = Modifier
                        .size(14.dp)
                        .padding(start = 2.dp)
                        .rotate(if (expanded) 90f else 0f),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = tool.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp, end = 4.dp),
                )
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Text(
                    text = toolSummary(tool.inputJson),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                )
                tool.durationMs?.let { ms ->
                    Text(
                        text = formatDuration(ms),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            if (expanded) {
                Column(modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                    Text(
                        text = tool.inputJson.take(400),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 4,
                    )
                    tool.output?.let { output ->
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Text(
                            text = output.take(2_000),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 20,
                            color = if (tool.isError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

/** One-line summary of a tool payload for the collapsed timeline. */
internal fun toolSummary(inputJson: String): String {
    val command = Regex(""""command"\s*:\s*"([^"]*)"""").find(inputJson)?.groupValues?.get(1)
    val raw = command ?: inputJson
        .trim()
        .trimStart('{')
        .trimEnd('}')
        .trim('"')
        .replace("\\n", " ")
    return raw.take(80).ifBlank { "…" }
}

/** `420ms` / `1.4s` — human duration for the timeline. */
internal fun formatDuration(ms: Long): String =
    if (ms >= 1_000) String.format(java.util.Locale.US, "%.1fs", ms / 1000.0) else "${ms}ms"

/**
 * Splits markdown into prose and ```fenced code segments so code can
 * render as a real block (language label + copy) instead of prose text.
 */
internal fun splitFences(markdown: String): List<FeedSegment> {
    val parts = mutableListOf<FeedSegment>()
    val prose = StringBuilder()
    val lines = markdown.split('\n')
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        if (line.trimStart().startsWith("```")) {
            if (prose.isNotEmpty()) {
                parts += FeedSegment.Prose(prose.toString())
                prose.setLength(0)
            }
            val lang = line.trimStart().removePrefix("```").trim()
            val body = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                body.append(lines[i]).append('\n')
                i++
            }
            parts += FeedSegment.Code(lang, body.toString().trimEnd('\n'))
            i++ // closing fence (or EOF)
        } else {
            prose.append(line).append('\n')
            i++
        }
    }
    if (prose.isNotBlank()) parts += FeedSegment.Prose(prose.toString())
    return parts
}

/** One rendered chunk of an assistant message. */
internal sealed interface FeedSegment {
    data class Prose(val text: String) : FeedSegment
    data class Code(val lang: String, val code: String) : FeedSegment
}

/**
 * Assistant message renderer: prose through the markdown renderer,
 * fenced code through [CodeBlockCard] (label + 1-tap copy + light
 * generic highlighting).
 */
@Composable
private fun FeedMarkdown(content: String) {
    val segments = remember(content) { splitFences(content) }
    Column(modifier = Modifier.fillMaxWidth()) {
        for (segment in segments) {
            when (segment) {
                is FeedSegment.Prose -> Markdown(
                    content = segment.text,
                    modifier = Modifier.fillMaxWidth(),
                )
                is FeedSegment.Code -> CodeBlockCard(lang = segment.lang, code = segment.code)
            }
        }
    }
}

@Composable
private fun CodeBlockCard(lang: String, code: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_600)
            copied = false
        }
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp),
            ) {
                Text(
                    text = lang.ifBlank { "code" }.uppercase(java.util.Locale.US),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            if (copied) DesignR.drawable.check else DesignR.drawable.copy,
                        ),
                        contentDescription = stringResource(R.string.composer_copy),
                        modifier = Modifier.size(16.dp),
                        tint = if (copied) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    text = highlightCode(code),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                    softWrap = false,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                )
            }
        }
    }
}

/**
 * Light generic syntax colouring (strings / comments / numbers) — no
 * external highlighter dependency, language-agnostic, visual only.
 */
internal fun highlightCode(src: String): AnnotatedString {
    val stringStyle = SpanStyle(color = Color(0xFFCE9178))
    val commentStyle = SpanStyle(color = Color(0xFF6A9955))
    val numberStyle = SpanStyle(color = Color(0xFFB5CEA8))
    return buildAnnotatedString {
        var i = 0
        val n = src.length
        while (i < n) {
            val c = src[i]
            val two = if (i + 1 < n) src.substring(i, i + 2) else ""
            when {
                two == "//" || c == '#' -> {
                    val end = src.indexOf('\n', i).let { if (it < 0) n else it }
                    append(src.substring(i, end))
                    addStyle(commentStyle, i, end)
                    i = end
                }
                c == '"' || c == '\'' -> {
                    val quote = c
                    var j = i + 1
                    while (j < n) {
                        if (src[j] == '\\') {
                            j += 2
                            continue
                        }
                        if (src[j] == quote) {
                            j++
                            break
                        }
                        j++
                    }
                    val end = j.coerceAtMost(n)
                    append(src.substring(i, end))
                    addStyle(stringStyle, i, end)
                    i = end
                }
                c.isDigit() -> {
                    var j = i
                    while (j < n && (src[j].isDigit() || src[j] == '.' || src[j] == '_')) j++
                    append(src.substring(i, j))
                    addStyle(numberStyle, i, j)
                    i = j
                }
                else -> {
                    append(c)
                    i++
                }
            }
        }
    }
}

@Composable
private fun ErrorRow(item: ErrorCard, onRetry: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(DesignR.drawable.triangle_alert),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = item.code,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                if (item.retryable) {
                    TextButton(onClick = onRetry) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
            Text(
                text = item.detail.take(1_200),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun StreamStatusRow(item: StreamStatus) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = item.detail ?: item.phase.name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
