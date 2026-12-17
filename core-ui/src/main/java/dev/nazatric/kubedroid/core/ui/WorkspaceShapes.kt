package dev.nazatric.kubedroid.core.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Stable
object WorkspaceShapes {
    val pill: Shape = RoundedCornerShape(50)
    val composer: Shape = SmoothedSquircleShape(24.dp)
    val panel: Shape = SmoothedSquircleShape(20.dp)
    val sheet: Shape = SmoothedSquircleShape(topRadius = 28.dp, bottomRadius = 0.dp)
}

/** Cubic continuous-corner shape; the control handles use the charter's 65% smoothing token. */
private class SmoothedSquircleShape(
    private val topRadius: Dp,
    private val bottomRadius: Dp = topRadius,
    private val smoothing: Float = 0.65f,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val maxRadius = minOf(size.width, size.height) / 2f
        val top = with(density) { topRadius.toPx() }.coerceAtMost(maxRadius)
        val bottom = with(density) { bottomRadius.toPx() }.coerceAtMost(maxRadius)
        val handleTop = top * smoothing
        val handleBottom = bottom * smoothing
        val right = size.width
        val bottomEdge = size.height
        val path = Path().apply {
            moveTo(top, 0f)
            lineTo(right - top, 0f)
            cubicTo(right - top + handleTop, 0f, right, top - handleTop, right, top)
            lineTo(right, bottomEdge - bottom)
            cubicTo(right, bottomEdge - bottom + handleBottom, right - bottom + handleBottom, bottomEdge, right - bottom, bottomEdge)
            lineTo(bottom, bottomEdge)
            cubicTo(bottom - handleBottom, bottomEdge, 0f, bottomEdge - bottom + handleBottom, 0f, bottomEdge - bottom)
            lineTo(0f, top)
            cubicTo(0f, top - handleTop, top - handleTop, 0f, top, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}
