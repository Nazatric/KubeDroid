package dev.nazatric.kubedroid.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Single registry for the small technical line-icon vocabulary used by the shell. */
enum class WorkspaceIcon {
    SidebarSimple, Plus, Sun, Moon, Check, X, ChatsTeardrop, TerminalWindow, Monitor,
    PaperPlaneRight, ArrowClockwise, WarningCircle, FolderSimple, GearSix,
}

@Stable
object WorkspaceIcons {
    val SidebarSimple = WorkspaceIcon.SidebarSimple
    val Plus = WorkspaceIcon.Plus
    val Sun = WorkspaceIcon.Sun
    val Moon = WorkspaceIcon.Moon
    val Check = WorkspaceIcon.Check
    val X = WorkspaceIcon.X
    val ChatsTeardrop = WorkspaceIcon.ChatsTeardrop
    val TerminalWindow = WorkspaceIcon.TerminalWindow
    val Monitor = WorkspaceIcon.Monitor
    val PaperPlaneRight = WorkspaceIcon.PaperPlaneRight
    val ArrowClockwise = WorkspaceIcon.ArrowClockwise
    val WarningCircle = WorkspaceIcon.WarningCircle
    val FolderSimple = WorkspaceIcon.FolderSimple
    val GearSix = WorkspaceIcon.GearSix
}

@Composable
fun WorkspaceIconView(
    icon: WorkspaceIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    val colors = WorkspaceThemeColors
    Canvas(modifier.size(size).then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)) {
        val color = colors.textPrimary
        val stroke = Stroke(width = this.size.minDimension * 0.085f, cap = StrokeCap.Round)
        val w = this.size.width
        val h = this.size.height
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, Offset(x1 * w, y1 * h), Offset(x2 * w, y2 * h), stroke.width, cap = StrokeCap.Round)
        when (icon) {
            WorkspaceIcon.Plus -> { line(.5f,.2f,.5f,.8f); line(.2f,.5f,.8f,.5f) }
            WorkspaceIcon.SidebarSimple -> { drawRoundRect(color, topLeft = Offset(.12f*w,.18f*h), size = androidx.compose.ui.geometry.Size(.76f*w,.64f*h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(.12f*w), style = stroke); line(.38f,.2f,.38f,.8f) }
            WorkspaceIcon.Sun -> { drawCircle(color, .2f*w, Offset(.5f*w,.5f*h), style=stroke); line(.5f,.05f,.5f,.16f); line(.5f,.84f,.5f,.95f); line(.05f,.5f,.16f,.5f); line(.84f,.5f,.95f,.5f); line(.18f,.18f,.27f,.27f); line(.73f,.73f,.82f,.82f); line(.18f,.82f,.27f,.73f); line(.73f,.27f,.82f,.18f) }
            WorkspaceIcon.Moon -> drawArc(color, 55f, 250f, false, Offset(.17f*w,.14f*h), androidx.compose.ui.geometry.Size(.68f*w,.72f*h), style=stroke)
            WorkspaceIcon.Check -> { line(.2f,.52f,.42f,.73f); line(.42f,.73f,.82f,.28f) }
            WorkspaceIcon.X -> { line(.25f,.25f,.75f,.75f); line(.75f,.25f,.25f,.75f) }
            WorkspaceIcon.ChatsTeardrop -> { drawRoundRect(color, Offset(.12f*w,.16f*h), androidx.compose.ui.geometry.Size(.76f*w,.6f*h), androidx.compose.ui.geometry.CornerRadius(.16f*w), style=stroke); line(.32f,.76f,.22f,.9f); line(.22f,.9f,.52f,.76f) }
            WorkspaceIcon.TerminalWindow -> { drawRoundRect(color, Offset(.1f*w,.16f*h), androidx.compose.ui.geometry.Size(.8f*w,.68f*h), androidx.compose.ui.geometry.CornerRadius(.12f*w), style=stroke); line(.25f,.4f,.4f,.5f); line(.4f,.5f,.25f,.61f); line(.52f,.62f,.72f,.62f) }
            WorkspaceIcon.Monitor -> drawRoundRect(color, Offset(.1f*w,.16f*h), androidx.compose.ui.geometry.Size(.8f*w,.58f*h), androidx.compose.ui.geometry.CornerRadius(.1f*w), style=stroke)
            WorkspaceIcon.PaperPlaneRight -> { line(.12f,.5f,.88f,.13f); line(.12f,.5f,.88f,.87f); line(.12f,.5f,.46f,.52f); line(.46f,.52f,.88f,.13f) }
            WorkspaceIcon.ArrowClockwise -> { drawArc(color, 35f, 275f, false, Offset(.18f*w,.18f*h), androidx.compose.ui.geometry.Size(.64f*w,.64f*h), style=stroke); line(.7f,.17f,.84f,.2f); line(.84f,.2f,.82f,.36f) }
            WorkspaceIcon.WarningCircle -> { drawCircle(color, .37f*w, Offset(.5f*w,.5f*h), style=stroke); line(.5f,.3f,.5f,.54f); drawCircle(color, stroke.width * .55f, Offset(.5f*w,.69f*h)) }
            WorkspaceIcon.FolderSimple -> { drawRoundRect(color, Offset(.12f*w,.29f*h), androidx.compose.ui.geometry.Size(.76f*w,.52f*h), androidx.compose.ui.geometry.CornerRadius(.08f*w), style=stroke); line(.16f,.29f,.16f,.19f); line(.16f,.19f,.43f,.19f); line(.43f,.19f,.52f,.29f) }
            WorkspaceIcon.GearSix -> { drawCircle(color, .29f*w, Offset(.5f*w,.5f*h), style=stroke); drawCircle(color, .09f*w, Offset(.5f*w,.5f*h), style=stroke) }
        }
    }
}
