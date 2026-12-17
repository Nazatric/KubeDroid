package dev.nazatric.kubedroid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.runtime.LinuxDistro
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentState
import dev.nazatric.kubedroid.core.runtime.RootfsInstallProgress
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable

@Composable
internal fun LinuxSetupView(
    state: LinuxEnvironmentState,
    onSelect: (LinuxDistro) -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onBasicShell: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    Column(
        modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WorkspaceIconView(WorkspaceIcons.TerminalWindow, "Linux", size = 34.dp)
        Spacer(Modifier.size(14.dp))
        Text("Set up Linux", color = colors.textPrimary, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.size(6.dp))
        Text("Choose a Linux system.", color = colors.textSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.size(22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DistroCard(LinuxDistro.UBUNTU, state.selectedDistro == LinuxDistro.UBUNTU, onSelect, Modifier.weight(1f))
            DistroCard(LinuxDistro.ALPINE, state.selectedDistro == LinuxDistro.ALPINE, onSelect, Modifier.weight(1f))
        }
        Spacer(Modifier.size(18.dp))
        when (val progress = state.progress) {
            is RootfsInstallProgress.FAILED -> {
                Text(progress.userMessage, color = colors.textSecondary, textAlign = TextAlign.Center)
                Spacer(Modifier.size(12.dp))
                PrimaryAction("Retry", onInstall)
                QuietAction("Use basic shell", onBasicShell)
            }
            RootfsInstallProgress.FETCHING_MANIFEST,
            RootfsInstallProgress.VERIFYING,
            RootfsInstallProgress.CONFIGURING,
            is RootfsInstallProgress.EXTRACTING -> {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.size(10.dp))
                Text(progressLabel(progress), color = colors.textSecondary)
                Spacer(Modifier.size(12.dp))
                QuietAction("Cancel", onCancel)
            }
            is RootfsInstallProgress.DOWNLOADING -> {
                val fraction = if (progress.totalBytes > 0) {
                    (progress.bytesRead.toFloat() / progress.totalBytes).coerceIn(0f, 1f)
                } else 0f
                LinearProgressIndicator(progress = fraction, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.size(10.dp))
                Text(progressLabel(progress), color = colors.textSecondary)
                Spacer(Modifier.size(12.dp))
                QuietAction("Cancel", onCancel)
            }
            RootfsInstallProgress.IDLE,
            is RootfsInstallProgress.READY -> {
                PrimaryAction(
                    if (state.installedDistro == state.selectedDistro) "Use ${state.selectedDistro.title}" else "Install",
                    onInstall,
                )
                QuietAction("Use basic shell", onBasicShell)
            }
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
    RootfsInstallProgress.IDLE -> "Ready"
    is RootfsInstallProgress.READY -> "Ready"
    is RootfsInstallProgress.FAILED -> progress.userMessage
}

@Composable
private fun DistroCard(distro: LinuxDistro, selected: Boolean, onSelect: (LinuxDistro) -> Unit, modifier: Modifier) {
    val colors = WorkspaceThemeColors
    Surface(
        modifier = modifier.heightIn(min = 104.dp)
            .tactileClickable { onSelect(distro) }
            .semantics { contentDescription = "${distro.title}, ${distro.badge}" },
        color = if (selected) colors.surfaceRaised else colors.surfaceLow,
        shape = WorkspaceShapes.composer,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) colors.accent else colors.borderSubtle),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(distro.title, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            Text(distro.badge, color = if (selected) colors.accent else colors.textMuted, style = MaterialTheme.typography.labelMedium)
            Text(distro.subtitle, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun PrimaryAction(label: String, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).tactileClickable(onClick = onClick),
        color = colors.accent,
        shape = WorkspaceShapes.composer,
    ) {
        Text(label, Modifier.padding(vertical = 15.dp), color = colors.onAccent, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun QuietAction(label: String, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Surface(
        modifier = Modifier.heightIn(min = 48.dp).tactileClickable(onClick = onClick),
        color = androidx.compose.ui.graphics.Color.Transparent,
        shape = WorkspaceShapes.pill,
    ) {
        Text(label, Modifier.padding(horizontal = 18.dp, vertical = 13.dp), color = colors.textMuted, textAlign = TextAlign.Center)
    }
}
