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
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

val SnappySpring = spring<Float>(dampingRatio = 0.72f, stiffness = 5_000f)
val ExpressiveSpring = spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)

enum class WorkspaceHaptic { LightTap, ModeTick, Done, Error }

class WorkspaceHaptics internal constructor(private val feedback: HapticFeedback) {
    fun success() {
        feedback.performHapticFeedback(HapticFeedbackType.LongPress)
        feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun attention() {
        repeat(3) { feedback.performHapticFeedback(HapticFeedbackType.LongPress) }
    }
}

@androidx.compose.runtime.Composable
fun rememberWorkspaceHaptics(): WorkspaceHaptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { WorkspaceHaptics(feedback) }
}

fun Modifier.tactileClickable(
    enabled: Boolean = true,
    haptic: WorkspaceHaptic = WorkspaceHaptic.LightTap,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = SnappySpring,
        label = "pressScale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(interactionSource = interaction, indication = null, enabled = enabled) {
        when (haptic) {
            WorkspaceHaptic.LightTap -> hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            WorkspaceHaptic.ModeTick -> hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            WorkspaceHaptic.Done -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            WorkspaceHaptic.Error -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
        onClick()
    }
}
