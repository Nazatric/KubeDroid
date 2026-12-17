package dev.nazatric.kubedroid.core.terminal

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeEffect
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.VTermKey

@OptIn(ExperimentalHazeApi::class)
@Composable
fun TerminalKeyBar(
    emulator: TerminalEmulator?,
    modifiers: StickyModifierState,
    onControlC: () -> Unit,
    onPaste: () -> Unit,
    hazeState: HazeState,
    blurStyle: HazeStyle,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    val armed by modifiers.snapshot.collectAsState()
    Row(
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(WorkspaceShapes.pill)
            .hazeEffect(state = hazeState, style = blurStyle)
            .background(colors.surface.copy(alpha = 0.88f))
            .border(1.dp, colors.borderSubtle, WorkspaceShapes.pill)
            .padding(horizontal = 5.dp, vertical = 4.dp)
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        KeyPill("Esc", false) { emulator?.dispatchKey(modifiers.modifierMaskAndConsume(), VTermKey.ESCAPE) }
        KeyPill("Tab", false) { emulator?.dispatchKey(modifiers.modifierMaskAndConsume(), VTermKey.TAB) }
        KeyPill("Ctrl", armed.ctrl) { modifiers.toggleCtrl() }
        KeyPill("Alt", armed.alt) { modifiers.toggleAlt() }
        KeyPill("↑", false) { emulator?.dispatchKey(modifiers.modifierMaskAndConsume(), VTermKey.UP) }
        KeyPill("↓", false) { emulator?.dispatchKey(modifiers.modifierMaskAndConsume(), VTermKey.DOWN) }
        KeyPill("←", false) { emulator?.dispatchKey(modifiers.modifierMaskAndConsume(), VTermKey.LEFT) }
        KeyPill("→", false) { emulator?.dispatchKey(modifiers.modifierMaskAndConsume(), VTermKey.RIGHT) }
        KeyPill("Ctrl+C", false, onControlC)
        KeyPill("Paste", false, onPaste)
    }
}

@Composable
private fun KeyPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Surface(
        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp)).tactileClickable(onClick = onClick),
        color = if (selected) colors.accent else colors.surfaceRaised,
        shape = RoundedCornerShape(18.dp),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
            color = if (selected) colors.onAccent else colors.textPrimary,
            fontSize = 14.sp,
            maxLines = 1,
        )
    }
}
