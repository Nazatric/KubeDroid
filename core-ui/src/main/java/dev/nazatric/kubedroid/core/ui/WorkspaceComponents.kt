package dev.nazatric.kubedroid.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

@Composable
fun WorkspaceModePill(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    Surface(modifier = modifier, color = colors.surfaceRaised, shape = WorkspaceShapes.pill) {
        Row(Modifier.fillMaxWidth().height(40.dp).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf("Chat" to WorkspaceIcons.ChatsTeardrop, "Terminal" to WorkspaceIcons.TerminalWindow, "Screen" to WorkspaceIcons.Monitor).forEach { (label, icon) ->
                val active = selected == label
                val bg by animateColorAsState(
                    targetValue = if (active) colors.surface else colors.surfaceRaised,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 5_000f),
                    label = "modeColor",
                )
                val pad by animateDpAsState(
                    targetValue = if (active) 5.dp else 4.dp,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 5_000f),
                    label = "modePadding",
                )
                Surface(
                    modifier = Modifier.weight(1f).height(34.dp).tactileClickable(haptic = WorkspaceHaptic.ModeTick) { onSelect(label) },
                    color = bg,
                    shape = WorkspaceShapes.pill,
                ) {
                    Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)) {
                        WorkspaceIconView(icon, contentDescription = null, size = 15.dp)
                        Text(label, color = if (active) colors.textPrimary else colors.textSecondary, style = androidx.compose.material3.MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun WorkspaceEmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        WorkspaceIconView(icon, contentDescription = null, size = 34.dp)
        Text(title, color = colors.textPrimary, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        Text(message, color = colors.textSecondary, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun WorkspaceLoading(modifier: Modifier = Modifier) {
    CircularProgressIndicator(modifier.size(28.dp), color = WorkspaceThemeColors.accent, strokeWidth = 2.dp)
}

@Composable
fun WorkspaceError(message: String, retryLabel: String = "Retry", onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    Row(modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        WorkspaceIconView(WorkspaceIcons.WarningCircle, contentDescription = null, size = 20.dp)
        Text(message, Modifier.weight(1f), color = colors.textPrimary)
        Text(retryLabel, Modifier.tactileClickable(onClick = onRetry).padding(12.dp), color = colors.accent)
    }
}
