package dev.nazatric.kubedroid.core.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adamglin.phosphoricons.RegularGroup
import com.adamglin.phosphoricons.regular.ArrowClockwise
import com.adamglin.phosphoricons.regular.ArrowLeft
import com.adamglin.phosphoricons.regular.ChatTeardrop
import com.adamglin.phosphoricons.regular.ArrowDown
import com.adamglin.phosphoricons.regular.Brain
import com.adamglin.phosphoricons.regular.CaretDown
import com.adamglin.phosphoricons.regular.Clock
import com.adamglin.phosphoricons.regular.Copy
import com.adamglin.phosphoricons.regular.SquaresFour
import com.adamglin.phosphoricons.regular.Cpu
import com.adamglin.phosphoricons.regular.Check
import com.adamglin.phosphoricons.regular.FolderSimple
import com.adamglin.phosphoricons.regular.GearSix
import com.adamglin.phosphoricons.regular.GitBranch
import com.adamglin.phosphoricons.regular.Plug
import com.adamglin.phosphoricons.regular.Monitor
import com.adamglin.phosphoricons.regular.Moon
import com.adamglin.phosphoricons.regular.PaperPlaneRight
import com.adamglin.phosphoricons.regular.Plus
import com.adamglin.phosphoricons.regular.SidebarSimple
import com.adamglin.phosphoricons.regular.Sun
import com.adamglin.phosphoricons.regular.TerminalWindow
import com.adamglin.phosphoricons.regular.WarningCircle
import com.adamglin.phosphoricons.regular.X

/** Central Phosphor registry. Keep icon selection and weight consistent across the workspace. */
@Stable
object WorkspaceIcons {
    val SidebarSimple: ImageVector = RegularGroup.SidebarSimple
    val Plus: ImageVector = RegularGroup.Plus
    val Sun: ImageVector = RegularGroup.Sun
    val Moon: ImageVector = RegularGroup.Moon
    val Check: ImageVector = RegularGroup.Check
    val X: ImageVector = RegularGroup.X
    val ChatsTeardrop: ImageVector = RegularGroup.ChatTeardrop
    val TerminalWindow: ImageVector = RegularGroup.TerminalWindow
    val Cpu: ImageVector = RegularGroup.Cpu
    val Monitor: ImageVector = RegularGroup.Monitor
    val PaperPlaneRight: ImageVector = RegularGroup.PaperPlaneRight
    val ArrowClockwise: ImageVector = RegularGroup.ArrowClockwise
    val ArrowLeft: ImageVector = RegularGroup.ArrowLeft
    val WarningCircle: ImageVector = RegularGroup.WarningCircle
    val FolderSimple: ImageVector = RegularGroup.FolderSimple
    val GearSix: ImageVector = RegularGroup.GearSix
    val GitBranch: ImageVector = RegularGroup.GitBranch
    val Plug: ImageVector = RegularGroup.Plug
    val CaretDown: ImageVector = RegularGroup.CaretDown
    val SquaresFour: ImageVector = RegularGroup.SquaresFour
    val Brain: ImageVector = RegularGroup.Brain
    val Clock: ImageVector = RegularGroup.Clock
    val ArrowDown: ImageVector = RegularGroup.ArrowDown
    val Copy: ImageVector = RegularGroup.Copy
}

@Composable
fun WorkspaceIconView(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tint: androidx.compose.ui.graphics.Color? = null,
) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = tint ?: WorkspaceThemeColors.textPrimary,
    )
}
