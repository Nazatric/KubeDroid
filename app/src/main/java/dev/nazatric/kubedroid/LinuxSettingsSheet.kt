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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.runtime.LinuxDistro
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentState
import dev.nazatric.kubedroid.core.runtime.RootfsInstallProgress
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.tactileClickable

@Composable
internal fun LinuxSettingsSheet(
    state: LinuxEnvironmentState,
    onSelect: (LinuxDistro) -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onBasicShell: () -> Unit,
    onReset: () -> Unit,
    startDesktopOnLaunch: Boolean,
    onStartDesktopOnLaunchChange: (Boolean) -> Unit,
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
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics { contentDescription = "Start desktop on launch" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Start desktop on launch", color = colors.textPrimary)
                Text("Opens Screen when KubeDroid starts.", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = startDesktopOnLaunch, onCheckedChange = onStartDesktopOnLaunchChange)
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
            if (progress is RootfsInstallProgress.FAILED) Text(progress.userMessage, color = colors.textSecondary)
            if (LinuxSheetPolicy.activeDistroStatus(state) != null && state.activeDistro == state.selectedDistro) {
                Surface(Modifier.fillMaxWidth().heightIn(min = 48.dp), color = colors.surfaceRaised, shape = WorkspaceShapes.composer) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        androidx.compose.foundation.Canvas(Modifier.size(9.dp)) { drawCircle(colors.success) }
                        Text(LinuxSheetPolicy.activeDistroStatus(state).orEmpty(), color = colors.textPrimary)
                    }
                }
            } else Button(
                onClick = onInstall,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) {
                Text(if (progress is RootfsInstallProgress.FAILED) "Retry" else if (state.installedDistro == state.selectedDistro) "Use ${state.selectedDistro.title}" else "Install ${state.selectedDistro.title}")
            }
            if (state.useBasicShell) {
                Surface(Modifier.fillMaxWidth().heightIn(min = 48.dp), color = colors.surfaceRaised, shape = WorkspaceShapes.composer) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        androidx.compose.foundation.Canvas(Modifier.size(9.dp)) { drawCircle(colors.success) }
                        Text("Basic shell is active", color = colors.textPrimary)
                    }
                }
            } else ActionRow("Use basic shell", WorkspaceIcons.TerminalWindow, colors.textPrimary, onBasicShell)
        }
        if (!busy && state.installedDistro != null) ActionRow("Reset Linux", WorkspaceIcons.X, colors.danger, onReset)
        Spacer(Modifier.size(8.dp))
    }
}

@Composable
private fun ActionRow(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Surface(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, colors.borderSubtle, WorkspaceShapes.composer).tactileClickable(onClick = onClick),
        color = colors.surface,
        shape = WorkspaceShapes.composer,
        tonalElevation = 0.dp,
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WorkspaceIconView(icon, label, tint = tint)
            Text(label, color = tint)
        }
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
