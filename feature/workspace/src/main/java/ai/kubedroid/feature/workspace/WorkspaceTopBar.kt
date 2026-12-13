package ai.kubedroid.feature.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import ai.kubedroid.core.design.R as DesignR

/**
 * Single-row workspace header (device report, PART 2): ONE crisp 56dp
 * row — a compact engine selector pill with a session status dot on the
 * left, three 48dp Lucide icon buttons (Live Preview / Raw Shell /
 * Settings) on the right. Zero second row, zero truncated text, the
 * gear always visible from 360dp. Startup/engine failures render as a
 * compact banner under the row with Details + Retry instead of crashing.
 *
 * Every prompt control (Model / Effort / Build·Plan) lives in the bottom
 * composer card, thumb-first — never in this bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceTopBar(
    state: WorkspaceUiState,
    error: WorkspaceError?,
    onMenuClick: () -> Unit,
    onModelPillClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    previewOpen: Boolean = false,
    onPreviewClick: () -> Unit = {},
    onShellClick: () -> Unit = {},
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onMenuClick,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.menu),
                        contentDescription = stringResource(R.string.workspace_menu),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ModelPill(
                    state = state,
                    healthy = error == null,
                    onClick = onModelPillClick,
                )
                Spacer(modifier = Modifier.size(4.dp))
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onPreviewClick,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.monitor),
                            contentDescription = stringResource(R.string.workspace_preview),
                            tint = if (previewOpen) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    IconButton(
                        onClick = onShellClick,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.terminal),
                            contentDescription = stringResource(R.string.raw_shell_title),
                            tint = if (state.shellOpen) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    IconButton(
                        onClick = onSettingsClick,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.settings),
                            contentDescription = stringResource(R.string.workspace_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            // P1.6-b2: calm cold-boot pill — a subtle line, never a red
            // banner for the expected 10-15s container warm-up.
            state.bootNote?.let { note -> BootPill(note = note) }
            error?.let { failure ->
                ErrorBanner(
                    error = failure,
                    onRetry = onRetry,
                    onDismiss = onDismissError,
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

/**
 * P1.6-b2: calm cold-boot status ("Starting OpenCode...") — one subtle
 * pill under the header row while the container warms up. Never red:
 * a slow boot is expected on this device, not a failure.
 */
@Composable
private fun BootPill(note: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(50),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape,
                        ),
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Active model & engine pill (Phase B): short model name + chevron,
 * a live status dot, and the FREE/API source tag — one tap opens the
 * unified model & account picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPill(
    state: WorkspaceUiState,
    healthy: Boolean,
    onClick: () -> Unit,
) {
    val model = state.selectedModel
    val label = model?.let { shortModelName(it.displayName) }
        ?: state.engineLabel.ifBlank { stringResource(R.string.engine_opencode) }
    val isFree = model?.isFree == true
    val sourceTag = when {
        model == null -> null
        isFree -> stringResource(R.string.model_source_free)
        else -> stringResource(R.string.model_source_api)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilterChip(
            selected = true,
            onClick = onClick,
            // P2 A3: the REAL provider brand mark on the model pill.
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
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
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
        if (sourceTag != null) {
            Text(
                text = sourceTag,
                style = MaterialTheme.typography.labelSmall,
                color = if (isFree) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Box(
            modifier = Modifier
                .padding(start = 8.dp)
                .size(8.dp)
                .background(
                    color = when {
                        !healthy -> MaterialTheme.colorScheme.error
                        label.isBlank() -> MaterialTheme.colorScheme.outlineVariant
                        else -> MaterialTheme.colorScheme.primary
                    },
                    shape = CircleShape,
                ),
        )
    }
}

/**
 * Compact inline failure banner: message with a Details expander and a
 * one-tap Retry (device report: startup failures must surface, never
 * crash).
 */
@Composable
private fun ErrorBanner(
    error: WorkspaceError,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(modifier = Modifier.padding(start = 10.dp, top = 4.dp, bottom = 4.dp, end = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(DesignR.drawable.triangle_alert),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = error.message,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                )
                if (error.detail.isNotBlank()) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(
                            text = stringResource(
                                if (expanded) R.string.action_hide_details
                                else R.string.action_details,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                if (error.retryable) {
                    TextButton(onClick = onRetry) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        painter = painterResource(DesignR.drawable.x),
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            if (expanded) {
                Text(
                    text = error.detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                    maxLines = 16,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
    }
}
