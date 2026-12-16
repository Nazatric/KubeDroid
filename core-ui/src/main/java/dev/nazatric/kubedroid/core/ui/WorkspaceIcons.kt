package dev.nazatric.kubedroid.core.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adamglin.phosphoricons.Regular

/** Central Phosphor registry. Keep icon selection and weight consistent across the workspace. */
@Stable
object WorkspaceIcons {
    val SidebarSimple: ImageVector = Regular.SidebarSimple
    val Plus: ImageVector = Regular.Plus
    val Sun: ImageVector = Regular.Sun
    val Moon: ImageVector = Regular.Moon
    val Check: ImageVector = Regular.Check
    val X: ImageVector = Regular.X
    val ChatsTeardrop: ImageVector = Regular.ChatsTeardrop
    val TerminalWindow: ImageVector = Regular.TerminalWindow
    val Monitor: ImageVector = Regular.Monitor
    val PaperPlaneRight: ImageVector = Regular.PaperPlaneRight
    val ArrowClockwise: ImageVector = Regular.ArrowClockwise
    val WarningCircle: ImageVector = Regular.WarningCircle
    val FolderSimple: ImageVector = Regular.FolderSimple
    val GearSix: ImageVector = Regular.GearSix
}

@Composable
fun WorkspaceIconView(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = WorkspaceThemeColors.textPrimary,
    )
}
