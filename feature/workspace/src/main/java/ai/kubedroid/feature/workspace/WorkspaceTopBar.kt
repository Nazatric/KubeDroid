package ai.kubedroid.feature.workspace

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.design.R as DesignR

/**
 * Two-row workspace header on a single [Surface] root.
 *
 * Device report (M6): stuffing the multi-row controls into a fixed-height
 * `TopAppBar` + sibling rows made the Scaffold stack them on one origin —
 * chips rendered over the status bar and labels overlapped each other.
 * This layout is one `Column` with `statusBarsPadding()`, one row per
 * purpose, `maxLines = 1` labels, and a 1dp divider so the feed starts
 * cleanly below on any width from 360dp.
 *
 * Row 1 — engine selector (OpenCode | Claude Code), Live Preview, Settings.
 * Row 2 — scrollable pills: Model (opens the Models sheet), Reasoning
 * (cycles effort — never five permanent chips), Mode (Build / Plan).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceTopBar(
    state: WorkspaceUiState,
    engineError: String?,
    onEngineSelected: (EngineId) -> Unit,
    onModelsClick: () -> Unit,
    onEffortSelected: (String) -> Unit,
    onPlanModeChanged: (Boolean) -> Unit,
    onSettingsClick: () -> Unit,
    previewOpen: Boolean = false,
    onPreviewClick: () -> Unit = {},
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            // Row 1: engines + primary actions.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EnginePill(
                    label = stringResource(R.string.engine_opencode),
                    selected = state.engineLabel == stringResource(R.string.engine_opencode),
                    onClick = { onEngineSelected(EngineId.OPENCODE) },
                )
                EnginePill(
                    label = stringResource(R.string.engine_claude),
                    selected = state.engineLabel == stringResource(R.string.engine_claude),
                    onClick = { onEngineSelected(EngineId.CLAUDE_CODE) },
                )
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = previewOpen,
                        onClick = onPreviewClick,
                        label = {
                            Text(
                                text = stringResource(R.string.workspace_preview),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(DesignR.drawable.picture_in_picture_2),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                    IconButton(onClick = onSettingsClick) {
                        Icon(
                            painter = painterResource(DesignR.drawable.settings),
                            contentDescription = stringResource(R.string.workspace_settings),
                        )
                    }
                }
            }

            // Row 2: model / reasoning / mode pills, scrollable — never wraps,
            // never overlaps row 1.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val selected = state.selectedModel
                FilterChip(
                    selected = false,
                    onClick = onModelsClick,
                    label = {
                        Text(
                            text = selected?.let {
                                "${it.displayName}${if (it.isFree) "  FREE" else ""}"
                            } ?: stringResource(R.string.model_pick),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
                FilterChip(
                    selected = false,
                    onClick = { onEffortSelected(nextEffort(state.effort)) },
                    label = {
                        Text(
                            text = "Effort: ${effortDisplay(state.effort)}",
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                )
                FilterChip(
                    selected = state.planMode,
                    onClick = { onPlanModeChanged(!state.planMode) },
                    label = {
                        Text(
                            text = if (state.planMode) {
                                stringResource(R.string.mode_plan)
                            } else {
                                stringResource(R.string.mode_build)
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                )
            }

            engineError?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }

            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
private fun EnginePill(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
            )
        },
    )
}

/** Cycles the five engine-normalized efforts (ARCHITECTURE §5). */
private fun nextEffort(current: String): String = when (current) {
    "off" -> "low"
    "low" -> "medium"
    "medium" -> "high"
    "high" -> "max"
    else -> "off"
}

private fun effortDisplay(effort: String): String = if (effort == "medium") "med" else effort
