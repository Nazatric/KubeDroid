package dev.nazatric.kubedroid

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors

@Composable
internal fun DiffReviewScreen(diff: String, onDismiss: () -> Unit) {
    var split by remember { mutableStateOf(false) }
    val colors = WorkspaceThemeColors
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.canvas) {
        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Review changes", Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { split = !split }) { Text(if (split) "Unified" else "Split") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            if (split) {
                val lines = remember(diff) { diff.lines() }
                val removed = lines.filter { it.startsWith("-") && !it.startsWith("---") }
                val added = lines.filter { it.startsWith("+") && !it.startsWith("+++") }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiffColumn("Before", removed, Modifier.weight(1f))
                    DiffColumn("After", added, Modifier.weight(1f))
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    items(diff.lines()) { line ->
                        Text(line, color = when {
                            line.startsWith("+") -> colors.success
                            line.startsWith("-") -> colors.danger
                            line.startsWith("@@") -> colors.accent
                            else -> colors.textSecondary
                        }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun DiffColumn(title: String, lines: List<String>, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    LazyColumn(modifier.heightIn(min = 200.dp)) {
        item { Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall) }
        items(lines) { line -> Text(line.drop(1), color = colors.textSecondary, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
    }
}
