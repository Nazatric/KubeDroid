package dev.nazatric.kubedroid.core.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.adamglin.phosphoricons.RegularGroup
import com.adamglin.phosphoricons.regular.ArrowClockwise
import com.adamglin.phosphoricons.regular.ChatTeardrop
import com.adamglin.phosphoricons.regular.Check
import com.adamglin.phosphoricons.regular.FolderSimple
import com.adamglin.phosphoricons.regular.GearSix
import com.adamglin.phosphoricons.regular.Monitor
import com.adamglin.phosphoricons.regular.Moon
import com.adamglin.phosphoricons.regular.PaperPlaneRight
import com.adamglin.phosphoricons.regular.Plus
import com.adamglin.phosphoricons.regular.SidebarSimple
import com.adamglin.phosphoricons.regular.Sun
import com.adamglin.phosphoricons.regular.TerminalWindow
import com.adamglin.phosphoricons.regular.WarningCircle
import com.adamglin.phosphoricons.regular.X

/** Single source of truth for icons used by KubeDroid UI. */
object WorkspaceIcons {
    val SidebarSimple: ImageVector = RegularGroup.SidebarSimple
    val Plus: ImageVector = RegularGroup.Plus
    val Sun: ImageVector = RegularGroup.Sun
    val Moon: ImageVector = RegularGroup.Moon
    val Check: ImageVector = RegularGroup.Check
    val Close: ImageVector = RegularGroup.X
    val Chat: ImageVector = RegularGroup.ChatTeardrop
    val Terminal: ImageVector = RegularGroup.TerminalWindow
    val Screen: ImageVector = RegularGroup.Monitor
    val Send: ImageVector = RegularGroup.PaperPlaneRight
    val Retry: ImageVector = RegularGroup.ArrowClockwise
    val Warning: ImageVector = RegularGroup.WarningCircle
    val Folder: ImageVector = RegularGroup.FolderSimple
    val Settings: ImageVector = RegularGroup.GearSix
}
