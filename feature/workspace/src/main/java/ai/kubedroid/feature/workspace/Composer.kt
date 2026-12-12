package ai.kubedroid.feature.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.agentbridge.FreeModelCatalog
import ai.kubedroid.core.agentbridge.ModelRef
import ai.kubedroid.core.design.R as DesignR

/**
 * OpenCode-style unified composer card (device report, PART 2): a sleek
 * surface with a **3dp left accent stripe** (primary for Build,
 * secondary for Plan), a borderless `Ask anything…` field, and the whole
 * control strip INSIDE the card bottom — Build/Plan toggle, Model,
 * Effort on the left; slash, attach and the send/stop circle on the
 * right. All prompt controls are thumb-first; the top bar stays clean.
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
    selectedModel: ModelRef?,
    onModelsClick: () -> Unit,
    effort: String,
    onEffortSelected: (String) -> Unit,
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
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            // Signature 3dp accent stripe — the mode reads at a glance.
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(accent),
            )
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
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 6.dp),
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Left: mode / model / effort chips (single line, scrollable).
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = planMode,
                            onClick = { onPlanModeChanged(!planMode) },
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
                        )
                        FilterChip(
                            selected = false,
                            onClick = onModelsClick,
                            label = {
                                Text(
                                    text = selectedModel?.let {
                                        shortModelName(it.displayName)
                                    } ?: stringResource(R.string.model_pick),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                        // Thinking pill: ONLY levels the selected model
                        // supports (metadata-driven); hidden entirely for
                        // models without reasoning.
                        val thinkingLevels = selectedModel?.let {
                            FreeModelCatalog.thinkingLevels(it)
                        }
                        if (thinkingLevels != null) {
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
                    // Right: slash / attach / send-stop.
                    IconButton(
                        onClick = onSlash,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.terminal),
                            contentDescription = stringResource(R.string.composer_slash),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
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

/** Keeps long model names to one chip line without ellipsis mid-word. */
internal fun shortModelName(displayName: String): String =
    displayName.take(22).let { if (displayName.length > 22) "$it…" else it }

private fun effortDisplay(effort: String): String = if (effort == "medium") "med" else effort
