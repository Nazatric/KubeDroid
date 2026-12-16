package dev.nazatric.kubedroid.core.ui

import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import sv.lib.squircleshape.SquircleShape

/** Continuous 65% corner smoothing keeps the workspace geometry consistent. */
object WorkspaceShapes {
    val pill: Shape = SquircleShape(percent = 100, smoothing = 65)
    val composer: Shape = SquircleShape(radius = 26.dp, smoothing = 65)
    val panel: Shape = SquircleShape(radius = 22.dp, smoothing = 65)
    val sheet: Shape = SquircleShape(topStart = 28.dp, topEnd = 28.dp, smoothing = 65)
}
