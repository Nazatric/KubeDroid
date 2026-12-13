package ai.kubedroid.feature.workspace

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.apksandbox.SpectatorState
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.feature.preview.LivePreviewSheet

/**
 * Post-pivot workspace shell (Stage 1 of the terminal pivot): the
 * custom HTTP/SSE chat bridge is deleted, so this screen hosts only
 * what actually works — the Live Desktop/APK Preview spectator and the
 * settings/setup navigation — while the PTY terminal tabs land in the
 * next stage. Every control here does something real; nothing is a
 * placeholder chip.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    onOpenSettings: () -> Unit,
    onBackToSetup: () -> Unit,
) {
    val sandboxState by SandboxRuntime.state.collectAsStateWithLifecycle()
    var menuOpen by remember { mutableStateOf(false) }
    // Read-only Live Spectator: frames in, nothing injected.
    var spectator by remember { mutableStateOf(SpectatorState()) }

    LaunchedEffect(Unit) {
        if (sandboxState.engine == null) onBackToSetup()
    }

    if (spectator.emergency) {
        LaunchedEffect(spectator.frame) {
            kotlinx.coroutines.delay(2_500)
            spectator = spectator.acknowledgeEmergency()
        }
    }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        painter = painterResource(DesignR.drawable.menu),
                        contentDescription = stringResource(R.string.workspace_menu),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                IconButton(
                    onClick = {
                        spectator = if (spectator.surface == SpectatorState.Surface.CLOSED) {
                            val pkg = runCatching { ApkPackageManager.runningPackages().firstOrNull() }
                                .getOrNull()
                            val now = System.currentTimeMillis()
                            if (pkg != null) spectator.openApk(pkg, now) else spectator.openLinux(now)
                        } else {
                            spectator.close()
                        }
                    },
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.monitor),
                        contentDescription = stringResource(R.string.workspace_preview),
                        tint = if (spectator.surface != SpectatorState.Surface.CLOSED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(DesignR.drawable.brand_opencode_wordmark),
                contentDescription = "OpenCode",
                modifier = Modifier.width(200.dp),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (sandboxState.engine != null) {
                    stringResource(R.string.home_runtime_ready)
                } else {
                    stringResource(R.string.home_runtime_starting)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "/workspace",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                ),
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }

    // Live Desktop / APK Preview — the working spectator subsystem.
    if (spectator.surface != SpectatorState.Surface.CLOSED) {
        ModalBottomSheet(
            onDismissRequest = { spectator = spectator.close() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            LivePreviewSheet(
                state = spectator,
                onSelectApk = {
                    val pkg = spectator.apkPackage
                        ?: runCatching { ApkPackageManager.runningPackages().firstOrNull() }
                            .getOrNull()
                    if (pkg != null) spectator = spectator.openApk(pkg, System.currentTimeMillis())
                },
                onSelectLinux = { spectator = spectator.openLinux(System.currentTimeMillis()) },
                onFrame = { spectator = spectator.onFrame(System.currentTimeMillis()) },
                onEmergencyStop = {
                    val pkg = spectator.apkPackage
                    val (next, _) = spectator.emergencyStop()
                    spectator = next
                    if (pkg != null) {
                        runCatching { ApkPackageManager.stop(pkg) }
                    }
                },
            )
        }
    }

    if (menuOpen) {
        ModalBottomSheet(
            onDismissRequest = { menuOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.settings),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.workspace_settings),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 4.dp),
                    )
                    IconButton(onClick = {
                        menuOpen = false
                        onOpenSettings()
                    }) {
                        Icon(
                            painter = painterResource(DesignR.drawable.chevron_right),
                            contentDescription = stringResource(R.string.workspace_settings),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.arrow_left),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.home_back_setup),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 4.dp),
                    )
                    IconButton(onClick = {
                        menuOpen = false
                        onBackToSetup()
                    }) {
                        Icon(
                            painter = painterResource(DesignR.drawable.chevron_right),
                            contentDescription = stringResource(R.string.home_back_setup),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            }
        }
    }
}
