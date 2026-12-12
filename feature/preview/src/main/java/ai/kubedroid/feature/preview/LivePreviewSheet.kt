package ai.kubedroid.feature.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.apksandbox.SandboxUiAgent
import ai.kubedroid.core.apksandbox.SpectatorState
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.DesktopCapture
import ai.kubedroid.core.sandbox.SandboxPaths
import ai.kubedroid.core.sandbox.SandboxRuntime
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Read-only Live Spectator: header (surface chips, READ-ONLY pill,
 * Emergency Stop, package + FPS + timestamp) over a polled frame of the
 * APK Sandbox or the Linux Xvfb desktop. Frames only — no touch ever
 * flows back (by design). Polling runs while this sheet is composed;
 * closing it stops the loop.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LivePreviewSheet(
    state: SpectatorState,
    onSelectApk: () -> Unit,
    onSelectLinux: () -> Unit,
    onFrame: () -> Unit,
    onEmergencyStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var stale by remember { mutableStateOf(false) }
    val frameTimes = remember { ArrayDeque<Long>() }

    LaunchedEffect(state.surface) {
        frame = null
        stale = false
        frameTimes.clear()
        if (state.surface == SpectatorState.Surface.CLOSED) return@LaunchedEffect
        while (true) {
            val bitmap = when (state.surface) {
                SpectatorState.Surface.APK -> fetchApkFrame()
                SpectatorState.Surface.LINUX -> fetchLinuxFrame(context)
                SpectatorState.Surface.CLOSED -> null
            }
            val now = System.currentTimeMillis()
            if (bitmap != null) {
                frame = bitmap.asImageBitmap()
                stale = false
                frameTimes.addLast(now)
                while (frameTimes.size > 1 && now - frameTimes.first() > 3_000) {
                    frameTimes.removeFirst()
                }
                onFrame()
            } else {
                stale = true
            }
            delay(SpectatorState.MIN_FRAME_INTERVAL_MS)
        }
    }

    val fps = remember(state.frame) {
        if (frameTimes.size < 2) 0 else {
            val span = (frameTimes.last() - frameTimes.first()).coerceAtLeast(1)
            (frameTimes.size - 1) * 1000 / span
        }
    }
    val header = when (state.surface) {
        SpectatorState.Surface.APK -> state.apkPackage
            ?: stringResource(R.string.preview_apk)
        SpectatorState.Surface.LINUX -> "Xvfb :1 · 1280×720"
        SpectatorState.Surface.CLOSED -> stringResource(R.string.preview_idle)
    }

    Surface(modifier = modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = state.surface == SpectatorState.Surface.APK,
                    onClick = onSelectApk,
                    label = { Text(stringResource(R.string.preview_apk)) },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(DesignR.drawable.picture_in_picture_2),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    },
                )
                FilterChip(
                    selected = state.surface == SpectatorState.Surface.LINUX,
                    onClick = onSelectLinux,
                    label = { Text(stringResource(R.string.preview_linux)) },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(DesignR.drawable.terminal),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    },
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.shapes.small,
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.shield_check),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = stringResource(R.string.preview_readonly),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                IconButton(onClick = onEmergencyStop) {
                    Icon(
                        painter = painterResource(DesignR.drawable.x),
                        contentDescription = stringResource(R.string.preview_stop_content),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = header,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$fps fps · ${state.lastFrameAt.toClockTime()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .padding(8.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center,
            ) {
                val current = frame
                if (current != null) {
                    Image(
                        bitmap = current,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = when {
                                state.surface == SpectatorState.Surface.APK ->
                                    stringResource(R.string.preview_hint_apk)
                                state.surface == SpectatorState.Surface.LINUX ->
                                    stringResource(R.string.preview_hint_linux)
                                stale -> stringResource(R.string.preview_stale)
                                else -> stringResource(R.string.preview_idle)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // P0-4: a WORKING action instead of dead text —
                        // brings up the guest session + Xvfb :1 + openbox.
                        if (state.surface == SpectatorState.Surface.LINUX) {
                            val scope = rememberCoroutineScope()
                            var starting by remember { mutableStateOf(false) }
                            var desktopError by remember { mutableStateOf<String?>(null) }
                            // P1.5-b6 (video_1.mp4 01:00–01:02.5): a tap
                            // that succeeds must SAY so — success used to
                            // render identically to idle (no progress, no
                            // error, no state change).
                            var desktopStatus by remember { mutableStateOf<String?>(null) }
                            desktopStatus?.let { status ->
                                Text(
                                    text = status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                            Button(
                                enabled = !starting,
                                onClick = {
                                    if (starting) return@Button
                                    starting = true
                                    desktopError = null
                                    desktopStatus =
                                        context.getString(R.string.preview_starting_desktop)
                                    scope.launch {
                                        // Mandate: explicit runtime session
                                        // first, then the desktop chain
                                        // (Xvfb `:1 -screen 0 1280x720x24` +
                                        // openbox + `test -S /tmp/.X11-unix/X1`
                                        // inside SandboxSupervisor.startDesktop).
                                        val runtime = SandboxRuntime.ensureRuntimeSession()
                                        val result = if (runtime.isFailure) {
                                            runtime
                                        } else {
                                            SandboxRuntime.ensureDesktop()
                                        }
                                        desktopError = when {
                                            result.isFailure -> result.exceptionOrNull()?.message
                                                ?: "could not start the desktop"
                                            !SandboxRuntime.desktopAlive() ->
                                                "Xvfb did not create /tmp/.X11-unix/X1"
                                            else -> null
                                        }
                                        if (desktopError == null) {
                                            // Confirmed: processes alive AND
                                            // the X1 socket was verified by
                                            // startDesktop before returning.
                                            desktopStatus = context.getString(
                                                R.string.preview_desktop_ready,
                                            )
                                        } else {
                                            desktopStatus = null
                                        }
                                        starting = false
                                    }
                                },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (starting) {
                                        androidx.compose.material3.CircularWavyProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            if (starting) {
                                                R.string.preview_starting_desktop
                                            } else {
                                                R.string.preview_start_desktop
                                            },
                                        ),
                                    )
                                }
                            }
                            desktopError?.let { message ->
                                Text(
                                    text = stringResource(R.string.preview_desktop_failed, message),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Poll source: resumed sandboxed activity frame over the agent socket. */
private suspend fun fetchApkFrame(): Bitmap? = runCatching {
    if (!SandboxUiAgent.registered) return null
    val base64 = ai.kubedroid.core.apksandbox.AgentClient.payload(
        ai.kubedroid.core.apksandbox.AgentProtocol.Request(
            UUID.randomUUID().toString(),
            "screenshot",
            maxWidth = 800,
        ),
    )
    val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}.getOrNull()

/** Poll source: Xvfb framebuffer through the shared DesktopCapture path. */
private suspend fun fetchLinuxFrame(context: Context): Bitmap? = runCatching {
    val engine = SandboxRuntime.state.value.engine ?: return null
    val png = DesktopCapture.capturePng(SandboxPaths.from(context), engine, 800) ?: return null
    BitmapFactory.decodeByteArray(png, 0, png.size)
}.getOrNull()

private fun Long.toClockTime(): String {
    if (this <= 0L) return "--:--:--"
    val formatter = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
    return formatter.format(java.util.Date(this))
}
