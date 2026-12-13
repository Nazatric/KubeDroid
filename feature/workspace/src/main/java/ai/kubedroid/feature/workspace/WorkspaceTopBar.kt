package ai.kubedroid.feature.workspace

import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.design.R as DesignR

/**
 * P2 B1 floating translucent header: ONE overlay row — circular
 * Chats & Subagents drawer button (left), the Chat/Runtime pill
 * (title + live dot + `This phone · /workspace`, center), circular
 * Live Preview (tinted when active) + New Chat (right). A soft fade
 * scrim replaces the hard divider: the feed scrolls beneath and fades
 * out. The permanent `Raw shell` bar is GONE — the Terminal lives in
 * its own bottom sheet (menu → Terminal).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceTopBar(
    state: WorkspaceUiState,
    error: WorkspaceError?,
    onMenuClick: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    previewOpen: Boolean = false,
    onPreviewClick: () -> Unit = {},
    onNewChatClick: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // Soft fade scrim — never a hard 1dp divider.
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xF2000000),
                        Color(0xCC000000),
                        Color(0x00000000),
                    ),
                ),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularHeaderButton(
                onClick = onMenuClick,
                icon = DesignR.drawable.menu,
                description = stringResource(R.string.workspace_menu),
            )
            Spacer(modifier = Modifier.size(6.dp))
            ChatRuntimePill(
                state = state,
                error = error,
                onClick = onMenuClick,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.size(6.dp))
            CircularHeaderButton(
                onClick = onPreviewClick,
                icon = DesignR.drawable.monitor,
                description = stringResource(R.string.workspace_preview),
                active = previewOpen,
            )
            Spacer(modifier = Modifier.size(4.dp))
            CircularHeaderButton(
                onClick = onNewChatClick,
                icon = DesignR.drawable.plus,
                description = stringResource(R.string.b1_new_chat),
            )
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
    }
}

/** 40dp circular header button with a tinted active state. */
@Composable
private fun CircularHeaderButton(
    onClick: () -> Unit,
    @androidx.annotation.DrawableRes icon: Int,
    description: String,
    active: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(
                if (active) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = description,
            modifier = Modifier.size(20.dp),
            tint = if (active) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/**
 * Center Chat/Runtime pill: title + green/amber/red dot + the runtime
 * path. Tap opens the Chats & Subagents drawer (same as the menu
 * button — one drawer, two entry points).
 */
@Composable
private fun ChatRuntimePill(
    state: WorkspaceUiState,
    error: WorkspaceError?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when {
        error != null -> MaterialTheme.colorScheme.error
        state.streaming || state.bootNote != null -> Color(0xFFF59E0B)
        else -> Color(0xFF22C55E)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(dotColor, CircleShape),
        )
        Spacer(modifier = Modifier.size(7.dp))
        Column {
            Text(
                text = state.engineLabel.ifBlank { stringResource(R.string.engine_opencode) },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.b1_runtime_path),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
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
