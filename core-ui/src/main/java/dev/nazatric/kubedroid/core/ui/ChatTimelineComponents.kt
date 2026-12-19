package dev.nazatric.kubedroid.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.agent.AcpToolCallStatus
import dev.nazatric.kubedroid.core.agent.AssistantTurn
import dev.nazatric.kubedroid.core.agent.TimelineToolCall

@Composable
fun UserTimelineMessage(text: String, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            Modifier.fillMaxWidth(.86f).background(colors.surfaceRaised, WorkspaceShapes.composer)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(text, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun AssistantTimelineTurn(turn: AssistantTurn, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(turn.agentName ?: "Assistant", color = colors.textPrimary, style = MaterialTheme.typography.labelLarge)
            turn.modelName?.takeIf(String::isNotBlank)?.let {
                Text("· $it", color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (turn.thoughtText.isNotBlank()) ThinkingBlock(turn.id, turn.thoughtText, turn.isStreaming && turn.text.isBlank())
        if (turn.planSteps.isNotEmpty()) PlanChecklist(turn.id, turn.planSteps.map { it.title to it.status })
        if (turn.toolCalls.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                turn.toolCalls.forEach { call -> ToolCallStep(call) }
            }
        }
        if (turn.text.isNotBlank()) MarkdownMessageText(turn.text)
    }
}

@Composable
private fun ThinkingBlock(id: String, thoughtText: String, thinking: Boolean) {
    val colors = WorkspaceThemeColors
    var expanded by remember(id) { mutableStateOf(thinking) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "thoughtChevron")
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).tactileClickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WorkspaceIconView(WorkspaceIcons.Brain, "Thinking", size = 18.dp)
            Text(if (thinking) "Thinking..." else "Thought", Modifier.weight(1f), color = colors.textSecondary, style = MaterialTheme.typography.labelMedium)
            WorkspaceIconView(WorkspaceIcons.CaretDown, if (expanded) "Collapse thought" else "Expand thought", Modifier.rotate(rotation), size = 18.dp)
        }
        AnimatedVisibility(expanded) {
            Row(Modifier.padding(start = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(2.dp).fillMaxHeight().background(colors.borderSubtle, RoundedCornerShape(2.dp)))
                Text(thoughtText, Modifier.weight(1f).padding(vertical = 8.dp), color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ToolCallStep(call: TimelineToolCall) {
    val colors = WorkspaceThemeColors
    val expandable = !call.summary.isNullOrBlank() || !call.diffText.isNullOrBlank()
    var expanded by remember(call.id) { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "toolChevron")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.borderSubtle))
        Column(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    .tactileClickable(enabled = expandable) { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val (icon, tint, description) = when (call.status) {
                    AcpToolCallStatus.PENDING, AcpToolCallStatus.IN_PROGRESS -> Triple(WorkspaceIcons.Clock, colors.accent, "Working")
                    AcpToolCallStatus.COMPLETED -> Triple(WorkspaceIcons.Check, colors.success, "Done")
                    AcpToolCallStatus.FAILED -> Triple(WorkspaceIcons.WarningCircle, colors.danger, "Failed")
                }
                WorkspaceIconView(icon, description, size = 18.dp, tint = tint)
                Text(call.title, Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                if (expandable) WorkspaceIconView(WorkspaceIcons.CaretDown, if (expanded) "Collapse details" else "Show details", Modifier.rotate(rotation), size = 18.dp)
            }
            AnimatedVisibility(expanded) {
                val diff = call.diffText
                if (!diff.isNullOrBlank()) InlineDiffText(diff)
                else call.summary?.let {
                    Text(it, Modifier.padding(start = 28.dp, bottom = 10.dp), color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun InlineDiffText(diff: String) {
    val colors = WorkspaceThemeColors
    Column(Modifier.fillMaxWidth().padding(start = 28.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        diff.lineSequence().take(80).forEach { line ->
            val added = line.startsWith("+") && !line.startsWith("+++")
            val removed = line.startsWith("-") && !line.startsWith("---")
            val tint = when { added -> colors.success; removed -> colors.danger; else -> colors.textSecondary }
            val wash = when { added -> colors.success.copy(alpha = .10f); removed -> colors.danger.copy(alpha = .10f); else -> androidx.compose.ui.graphics.Color.Transparent }
            Text(line, Modifier.fillMaxWidth().background(wash).padding(horizontal = 6.dp, vertical = 2.dp), color = tint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PlanChecklist(id: String, steps: List<Pair<String, String>>) {
    val colors = WorkspaceThemeColors
    var expanded by remember(id) { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "planChevron")
    val done = steps.count { it.second.equals("completed", true) || it.second.equals("done", true) }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).tactileClickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Steps · $done/${steps.size}", Modifier.weight(1f), color = colors.textSecondary, style = MaterialTheme.typography.labelMedium)
            WorkspaceIconView(WorkspaceIcons.CaretDown, if (expanded) "Collapse steps" else "Expand steps", Modifier.rotate(rotation), size = 18.dp)
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                steps.forEach { (title, status) ->
                    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WorkspaceIconView(if (status.equals("completed", true) || status.equals("done", true)) WorkspaceIcons.Check else WorkspaceIcons.Clock, title, size = 16.dp)
                        Text(title, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
