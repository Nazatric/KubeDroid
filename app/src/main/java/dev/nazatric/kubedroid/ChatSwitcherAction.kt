package dev.nazatric.kubedroid

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable

@Composable
internal fun SwitcherActionRow(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    val contentColor = if (enabled) colors.textPrimary else colors.textMuted
    Surface(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, colors.borderSubtle, WorkspaceShapes.composer)
            .tactileClickable(enabled = enabled, onClick = onClick),
        color = colors.surface,
        shape = WorkspaceShapes.composer,
        tonalElevation = 0.dp,
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WorkspaceIconView(icon, label, tint = contentColor)
            Text(label, color = contentColor)
        }
    }
}
