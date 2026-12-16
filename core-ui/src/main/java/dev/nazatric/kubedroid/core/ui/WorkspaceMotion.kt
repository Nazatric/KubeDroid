package dev.nazatric.kubedroid.core.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role

object WorkspaceMotion {
    val SnappySpring = spring<Float>(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
    val ExpressiveSpring = spring<Float>(dampingRatio = 0.86f, stiffness = Spring.StiffnessLow)
}

/** Local haptic handle for screen-specific completion and error feedback. */
@androidx.compose.runtime.Composable
fun WorkspaceHaptics() = LocalHapticFeedback.current

fun Modifier.tactileClickable(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClick: () -> Unit,
): Modifier = composed {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = WorkspaceMotion.SnappySpring,
        label = "tactile press scale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(
        enabled = enabled,
        role = role,
        interactionSource = interactionSource,
        indication = null,
    ) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }
}
