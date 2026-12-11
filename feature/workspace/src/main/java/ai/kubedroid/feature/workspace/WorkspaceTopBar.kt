package ai.kubedroid.feature.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.design.R as DesignR

/**
 * Expressive top bar: engine pills, model picker trigger with FREE badges,
 * effort ButtonGroup, Build/Plan mode toggle, settings entry. The bar stays
 * two compact rows so the feed keeps the vertical space.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    TopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
            }
        },
        actions = {
            FilterChip(
                selected = previewOpen,
                onClick = onPreviewClick,
                label = { Text(stringResource(R.string.workspace_preview)) },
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
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onModelsClick, modifier = Modifier.weight(1f, fill = false)) {
            val selected = state.selectedModel
            Text(
                text = selected?.let { "${it.displayName}${if (it.isFree) "  FREE" else ""}" }
                    ?: stringResource(R.string.model_pick),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        EffortSelector(
            selected = state.effort,
            onSelected = onEffortSelected,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onPlanModeChanged(!state.planMode) }) {
            Text(
                text = if (state.planMode) {
                    stringResource(R.string.mode_plan)
                } else {
                    stringResource(R.string.mode_build)
                },
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
    if (engineError != null) {
        Text(
            text = engineError,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun EnginePill(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EffortSelector(
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val efforts = listOf("off", "low", "medium", "high", "max")
    // Wrapped chips: engine-normalized effort ids (ARCHITECTURE §5).
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        efforts.forEach { effort ->
            FilterChip(
                selected = selected == effort,
                onClick = { onSelected(effort) },
                label = { Text(effort, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}
