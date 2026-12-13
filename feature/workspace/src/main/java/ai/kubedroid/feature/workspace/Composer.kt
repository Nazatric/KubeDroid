package ai.kubedroid.feature.workspace

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kubedroid.core.agentbridge.FreeModelCatalog
import ai.kubedroid.core.agentbridge.ModelRef
import ai.kubedroid.core.design.R as DesignR

/**
 * P2 B2 compact composer (DSH-style, clean-room): a card that ALWAYS
 * wraps its content height — the feed owns every `weight(1f)` above it.
 *
 * Layout (top → bottom): draft attachments, borderless 1–5 auto-line
 * `Ask anything…` field, mid-reply queue chip, then the floating
 * control bar — Model pill (real provider icon, opens the unified
 * picker), Plan|Build popover (with the access scope), Thinking pill
 * (only when the model declares levels), scroll-to-bottom, context
 * ring (tap → token breakdown + /compact), `/`, attach, queue-during-
 * reply, send/stop.
 *
 * `ComposerLayoutGuardTest` locks the wrap-content contract by source
 * scan: no `fillMaxHeight`, no root `weight(`, maxLines=5.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Composer(
    streaming: Boolean,
    canSend: Boolean,
    draftAttachments: List<String>,
    onClearAttachments: () -> Unit,
    onAttachClick: () -> Unit,
    onSend: (String) -> Boolean,
    onStop: () -> Unit,
    onSlash: () -> Unit,
    planMode: Boolean,
    onPlanModeChanged: (Boolean) -> Unit,
    accessLabel: String,
    selectedModel: ModelRef?,
    effort: String,
    onEffortSelected: (String) -> Unit,
    onModelPillClick: () -> Unit = {},
    contextPercent: Int? = null,
    contextDetail: String? = null,
    onCompact: () -> Unit = {},
    queuedText: String? = null,
    onQueue: (String) -> Unit = {},
    onSendQueued: () -> Unit = {},
    onScrollToEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var draft by remember { mutableStateOf("") }
    val accent = if (planMode) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            // P0-2: the accent stripe is DRAWN, never measured — a
            // fillMaxHeight child inflates this Row to full screen height
            // (non-weighted children receive the parent's full height
            // constraint), which starves the message feed above and made
            // the composer look like a giant hollow rectangle.
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        color = accent,
                        topLeft = Offset.Zero,
                        size = Size(3.dp.toPx(), size.height),
                    )
                },
        ) {
            Column(modifier = Modifier.weight(1f).padding(start = 10.dp, top = 8.dp, end = 8.dp, bottom = 6.dp)) {
                if (draftAttachments.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 6.dp),
                    ) {
                        for (name in draftAttachments) {
                            SuggestionChip(
                                onClick = onClearAttachments,
                                label = {
                                    Text(
                                        text = name.substringAfterLast('/'),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        // Phase B: 1–5 auto-expanding lines, then scroll —
                        // the composer NEVER takes a weight of the screen.
                        .heightIn(min = 40.dp, max = 140.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(
                        MaterialTheme.colorScheme.primary,
                    ),
                    minLines = 1,
                    maxLines = 5,
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.composer_ask_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        }
                    },
                )
                // P2 B2: mid-reply message queue — the chip names the
                // queued text and `Send now` interrupts + dispatches.
                if (queuedText != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.b2_queued_prefix) + " · " + queuedText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onSendQueued) {
                            Text(
                                text = stringResource(R.string.b2_send_now),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 6.dp),
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Left: Model / Plan·Build / Thinking (one scroll line).
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ModelChip(
                            model = selectedModel,
                            fallbackLabel = stringResource(R.string.model_pick),
                            onClick = onModelPillClick,
                        )
                        PlanMenuChip(
                            planMode = planMode,
                            onPlanModeChanged = onPlanModeChanged,
                            accessLabel = accessLabel,
                        )
                        // Thinking pill: shown whenever the selected model
                        // declares AT LEAST TWO levels (metadata-driven);
                        // hidden for models without reasoning.
                        val thinkingLevels = selectedModel?.let {
                            FreeModelCatalog.thinkingLevels(it)
                        }
                        if (thinkingLevels != null && thinkingLevels.size >= 2) {
                            val active = if (thinkingLevels.contains(effort)) {
                                effort
                            } else {
                                thinkingLevels.first()
                            }
                            FilterChip(
                                selected = active != "off",
                                onClick = {
                                    onEffortSelected(
                                        FreeModelCatalog.nextLevel(thinkingLevels, active),
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(
                                            R.string.composer_thinking,
                                            effortDisplay(active),
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                },
                            )
                        }
                    }
                    // Right: scroll-to-bottom / context ring / `/` /
                    // attach / queue-during-reply / send-stop.
                    IconButton(
                        onClick = onScrollToEnd,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.chevron_down),
                            contentDescription = stringResource(R.string.b2_context_ring),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ContextRing(
                        percent = contextPercent,
                        detail = contextDetail,
                        onCompact = onCompact,
                    )
                    FilterChip(
                        selected = false,
                        onClick = onSlash,
                        label = {
                            // P0-2: a REAL "/" slash chip — never the
                            // `>_` terminal glyph.
                            Text(
                                text = "/",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        },
                    )
                    IconButton(
                        onClick = onAttachClick,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.paperclip),
                            contentDescription = stringResource(R.string.composer_attach),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (streaming) {
                        // Queue the draft for right after the reply.
                        if (draft.isNotBlank()) {
                            FilledIconButton(
                                onClick = {
                                    onQueue(draft)
                                    draft = ""
                                },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    painter = painterResource(DesignR.drawable.send),
                                    contentDescription = stringResource(R.string.b2_queue_hint),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        FilledIconButton(
                            onClick = onStop,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                painter = painterResource(DesignR.drawable.square),
                                contentDescription = stringResource(R.string.composer_stop),
                            )
                        }
                    } else {
                        FilledIconButton(
                            onClick = {
                                if (canSend && draft.isNotBlank() && onSend(draft)) {
                                    draft = ""
                                }
                            },
                            enabled = canSend && draft.isNotBlank(),
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                painter = painterResource(DesignR.drawable.send),
                                contentDescription = stringResource(R.string.composer_send),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Unified-picker entry: real provider mark + short model name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelChip(
    model: ModelRef?,
    fallbackLabel: String,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = true,
        onClick = onClick,
        leadingIcon = model?.let { providerIconFor(it.provider) }?.let { icon ->
            {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        },
        label = {
            Text(
                text = model?.let { shortModelName(it.displayName) } ?: fallbackLabel,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingIcon = {
            Icon(
                painter = painterResource(DesignR.drawable.chevron_down),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
        },
    )
}

/** Plan|Build popover with the access scope (Full Access | folder). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlanMenuChip(
    planMode: Boolean,
    onPlanModeChanged: (Boolean) -> Unit,
    accessLabel: String,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = planMode,
            onClick = { expanded = true },
            label = {
                Text(
                    text = if (planMode) {
                        stringResource(R.string.mode_plan)
                    } else {
                        stringResource(R.string.mode_build)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                )
            },
            trailingIcon = {
                Icon(
                    painter = painterResource(DesignR.drawable.chevron_down),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.mode_plan)) },
                onClick = {
                    onPlanModeChanged(true)
                    expanded = false
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.mode_build)) },
                onClick = {
                    onPlanModeChanged(false)
                    expanded = false
                },
            )
            HorizontalDivider()
            // Read-only scope row: Full Access or the mounted folder.
            DropdownMenuItem(
                text = {
                    Text(
                        text = accessLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = { expanded = false },
                enabled = false,
            )
        }
    }
}

/**
 * `XX%` context-window ring — tap for the token breakdown and a
 * one-tap `/compact`. Hidden until the engine reports real usage
 * (never a guessed number).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContextRing(
    percent: Int?,
    detail: String?,
    onCompact: () -> Unit,
) {
    if (percent == null) return
    var expanded by remember { mutableStateOf(false) }
    Box {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable { expanded = true },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(
                    color = Color(0x33FFFFFF),
                    radius = size.minDimension / 2 - 2.dp.toPx(),
                    style = stroke,
                )
                drawArc(
                    color = Color(0xFF22C55E),
                    startAngle = -90f,
                    sweepAngle = percent.coerceIn(0, 100) * 3.6f,
                    useCenter = false,
                    style = stroke,
                    topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                    size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()),
                )
            }
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (detail != null) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = { expanded = false },
                    enabled = false,
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.b2_compact)) },
                onClick = {
                    expanded = false
                    onCompact()
                },
            )
        }
    }
}

/** Keeps long model names to one chip line without ellipsis mid-word. */
internal fun shortModelName(displayName: String): String =
    displayName.take(22).let { if (displayName.length > 22) "$it…" else it }

private fun effortDisplay(effort: String): String = if (effort == "medium") "med" else effort
