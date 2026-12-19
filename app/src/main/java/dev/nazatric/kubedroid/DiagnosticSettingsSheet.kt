package dev.nazatric.kubedroid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable

@Composable
fun DiagnosticSettingsSheet(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onExport: suspend () -> String?,
    onDismiss: () -> Unit,
) {
    val colors = WorkspaceThemeColors
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var exportInProgress by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.canvas) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(Modifier.size(48.dp).tactileClickable(onClick = onDismiss), color = colors.surfaceLow) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            WorkspaceIconView(WorkspaceIcons.ArrowLeft, contentDescription = "Back")
                        }
                    }
                    Text("Settings", Modifier.padding(start = 12.dp), color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
                }
                Text("Diagnostics", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp))
                Row(
                    Modifier.fillMaxWidth().padding(top = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Diagnostic logging", color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
                        Text("Save a small, redacted session log on this device.", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    }
                    Switch(checked = enabled, onCheckedChange = onEnabledChange, modifier = Modifier.semantics { contentDescription = "Diagnostic logging" })
                }
                Text("Secrets are removed before any line is written. Sessions stop at 5 MB. Exported logs go to Download/Logs.", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp))
                TextButton(
                    enabled = !exportInProgress,
                    onClick = {
                        exportInProgress = true
                        scope.launch {
                            exportMessage = runCatching { onExport() }
                                .fold(
                                    onSuccess = { if (it != null) "Saved to Download/Logs." else "No log is available to export yet." },
                                    onFailure = { "Could not save the log." },
                                )
                            exportInProgress = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp),
                ) {
                    Text(if (exportInProgress) "Saving log" else "Export current log")
                }
                exportMessage?.let { Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
