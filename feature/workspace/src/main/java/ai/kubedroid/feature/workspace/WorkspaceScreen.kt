package ai.kubedroid.feature.workspace

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.apksandbox.SpectatorState
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.feature.preview.LivePreviewSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Post-pivot workspace shell: the custom HTTP/SSE chat bridge is
 * deleted and the workspace IS the terminal — multi-tab PTY sessions
 * (OpenCode default) over the shared Shroot guest, plus the working
 * Live Desktop/APK Preview spectator and settings/setup navigation.
 * Every control here does something real; nothing is a placeholder.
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
                // Desktop/APK preview pill: green dot = a live surface
                // (Xvfb :1 socket or a running virtual APK), and opening
                // Linux auto-brings the desktop up when it is down so the
                // sheet streams frames instead of a dead panel.
                val previewScope = rememberCoroutineScope()
                var aliveTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(3_000)
                        aliveTick = System.currentTimeMillis()
                    }
                }
                val previewAlive = aliveTick.let {
                    SandboxRuntime.desktopAlive() ||
                        runCatching { ApkPackageManager.runningPackages().isNotEmpty() }
                            .getOrDefault(false)
                }
                IconButton(
                    onClick = {
                        spectator = if (spectator.surface == SpectatorState.Surface.CLOSED) {
                            val pkg = runCatching { ApkPackageManager.runningPackages().firstOrNull() }
                                .getOrNull()
                            val now = System.currentTimeMillis()
                            if (pkg != null) {
                                spectator.openApk(pkg, now)
                            } else {
                                if (!SandboxRuntime.desktopAlive()) {
                                    previewScope.launch {
                                        runCatching {
                                            SandboxRuntime.ensureGuestSession()
                                            SandboxRuntime.ensureDesktop()
                                        }
                                    }
                                }
                                spectator.openLinux(now)
                            }
                        } else {
                            spectator.close()
                        }
                    },
                ) {
                    Box {
                        Icon(
                            painter = painterResource(DesignR.drawable.monitor),
                            contentDescription = stringResource(R.string.workspace_preview),
                            tint = if (spectator.surface != SpectatorState.Surface.CLOSED) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (previewAlive) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 2.dp, y = (-2).dp)
                                    .size(8.dp)
                                    .background(Color(0xFF22C55E), CircleShape),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        // The terminal IS the workspace now: multi-tab PTY over the
        // shared Shroot session (OpenCode default, + New for the rest).
        TerminalWorkspace(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        )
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
