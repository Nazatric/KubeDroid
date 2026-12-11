package ai.kubedroid.feature.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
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
) {
    val listState = rememberLazyListState()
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
        modifier = modifier.fillMaxWidth(),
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
            Markdown(
                markdown = item.text,
                modifier = Modifier.fillMaxWidth(),
            )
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

@Composable
private fun ToolCardRow(tool: ToolCard) {
    val statusIcon = when (tool.status) {
        AgentEvent.ToolCall.Status.RUNNING -> DesignR.drawable.circle_dashed
        AgentEvent.ToolCall.Status.OK -> DesignR.drawable.check
        AgentEvent.ToolCall.Status.ERROR -> DesignR.drawable.triangle_alert
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(statusIcon),
                    contentDescription = null,
                    tint = if (tool.isError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = tool.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                )
            }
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
