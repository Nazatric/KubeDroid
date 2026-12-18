package dev.nazatric.kubedroid

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.runtime.LinuxDistro
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentState
import dev.nazatric.kubedroid.core.runtime.RootfsInstallProgress
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable

@Composable
internal fun LinuxSettingsSheet(
    state: LinuxEnvironmentState,
    onSelect: (LinuxDistro) -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onBasicShell: () -> Unit,
    onReset: () -> Unit,
) {
    val colors = WorkspaceThemeColors
    val progress = state.progress
    val busy = progress is RootfsInstallProgress.FETCHING_MANIFEST ||
        progress is RootfsInstallProgress.DOWNLOADING ||
        progress is RootfsInstallProgress.VERIFYING ||
        progress is RootfsInstallProgress.EXTRACTING ||
        progress is RootfsInstallProgress.CONFIGURING
    Column(Modifier.fillMaxWidth().border(1.dp, colors.borderSubtle, WorkspaceShapes.sheet).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Linux", color = colors.textPrimary, style = MaterialTheme.typography.headlineSmall)
        Text(
            "Active: ${if (state.useBasicShell) "Basic shell" else state.activeDistro?.title ?: "Not selected"}",
            color = colors.textSecondary,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(LinuxDistro.UBUNTU, LinuxDistro.ALPINE).forEach { distro ->
                Surface(
                    modifier = Modifier.weight(1f).tactileClickable(enabled = !busy) { onSelect(distro) }
                        .semantics { contentDescription = "${distro.title}, ${if (state.selectedDistro == distro) "Selected" else "Not selected"}" },
                    color = if (state.selectedDistro == distro) colors.surfaceRaised else colors.surfaceLow,
                    shape = WorkspaceShapes.composer,
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(distro.title, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        Text(distro.badge, color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (busy) {
            if (progress is RootfsInstallProgress.DOWNLOADING && progress.totalBytes > 0) {
                LinearProgressIndicator(
                    progress = (progress.bytesRead.toFloat() / progress.totalBytes).coerceIn(0f, 1f),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(progressLabel(progress), color = colors.textSecondary)
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        } else {
            if (progress is RootfsInstallProgress.FAILED) {
                Text(progress.userMessage, color = colors.textSecondary)
            }
            Button(
                onClick = onInstall,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) {
                Text(
                    when {
                        progress is RootfsInstallProgress.FAILED -> "Retry"
                        state.activeDistro == state.selectedDistro && !state.useBasicShell -> "Using ${state.selectedDistro.title}"
                        state.installedDistro == state.selectedDistro -> "Use ${state.selectedDistro.title}"
                        else -> "Install ${state.selectedDistro.title}"
                    },
                )
            }
            if (state.useBasicShell) {
                Button(
                    onClick = onBasicShell,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                ) { Text("Using basic shell") }
            } else {
                TextButton(onClick = onBasicShell, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Use basic shell") }
            }
        }
        if (!busy && state.installedDistro != null) {
            TextButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) { Text("Reset Linux") }
        }
        Spacer(Modifier.size(8.dp))
    }
}

private fun progressLabel(progress: RootfsInstallProgress): String = when (progress) {
    RootfsInstallProgress.FETCHING_MANIFEST -> "Getting download ready..."
    is RootfsInstallProgress.DOWNLOADING -> {
        val readMb = progress.bytesRead / (1024 * 1024)
        val totalMb = progress.totalBytes / (1024 * 1024)
        if (totalMb > 0) "Downloading... $readMb / $totalMb MB" else "Downloading..."
    }
    RootfsInstallProgress.VERIFYING -> "Checking file..."
    is RootfsInstallProgress.EXTRACTING -> "Unpacking..."
    RootfsInstallProgress.CONFIGURING -> "Getting things ready..."
    else -> "Getting things ready..."
}
