package ai.kubedroid.feature.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import ai.kubedroid.core.common.TapBus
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import kotlinx.coroutines.withTimeoutOrNull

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

    // P1.6-b3: the EXACT capture failure (scrot stderr / socket state) —
    // replaces the old unconditional "not running" guess.
    var frameError by remember { mutableStateOf<String?>(null) }
    val frameTimes = remember { ArrayDeque<Long>() }
    // P2 B4: one tap to fullscreen — Exit pill + Emergency Stop over a
    // stretched portrait frame; TapBus indicator stays attached.
    var fullscreen by remember { mutableStateOf(false) }

    LaunchedEffect(state.surface) {
        frame = null
        stale = false
        frameError = null
        frameTimes.clear()
        if (state.surface == SpectatorState.Surface.CLOSED) return@LaunchedEffect
        while (true) {
            var captureError: String? = null
            val bitmap = when (state.surface) {
                SpectatorState.Surface.APK -> fetchApkFrame()
                SpectatorState.Surface.LINUX -> {
                    // Device (02:40): a hung scrot kept the pane on
                    // "waiting for the first frame" forever — bound each
                    // poll so the REAL failure surfaces within 10s.
                    val bounded = withTimeoutOrNull(10_000L) {
                        fetchLinuxFrame(context)
                    } ?: LinuxFrame(null, "frame capture timed out after 10s")
                    captureError = bounded.error
                    bounded.bitmap
                }
                SpectatorState.Surface.CLOSED -> null
            }
            if (state.surface == SpectatorState.Surface.LINUX) {
                frameError = captureError
            }
            val now = System.currentTimeMillis()
            if (bitmap != null) {
                frame = bitmap.asImageBitmap()
                stale = false
                frameError = null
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
                    // Device (01:11): the long label wrapped to two squished
                    // lines on 360dp — one line, no wrap, compact text.
                    Text(
                        text = stringResource(R.string.preview_readonly),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                IconButton(onClick = onEmergencyStop) {
                    Icon(
                        painter = painterResource(DesignR.drawable.x),
                        contentDescription = stringResource(R.string.preview_stop_content),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
                IconButton(
                    onClick = { fullscreen = true },
                    enabled = frame != null,
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.maximize),
                        contentDescription = stringResource(R.string.preview_exit),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        // P2 B4: PORTRAIT windows stretch to fill (no
                        // crop, no letterbox); landscape keeps Fit.
                        contentScale = if (current.height > current.width) {
                            ContentScale.FillBounds
                        } else {
                            ContentScale.Fit
                        },
                    )
                    // P2: animated AI tap indicator at the coordinates
                    // broadcast by linux_gui_input / apk_tap (TapBus).
                    TapBusOverlay(surface = state.surface, bitmap = current)
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = when {
                                state.surface == SpectatorState.Surface.APK ->
                                    stringResource(R.string.preview_hint_apk)
                                state.surface == SpectatorState.Surface.LINUX -> {
                                    // P1.6-b3: ONE source of truth — the
                                    // socket probe decides "not running",
                                    // never the absence of a frame alone.
                                    when (
                                        DesktopUiLogic.linuxHint(
                                            desktopAlive = SandboxRuntime.desktopAlive(),
                                            frameError = frameError,
                                        )
                                    ) {
                                        LinuxHint.FRAME_ERROR ->
                                            frameError ?: stringResource(R.string.preview_stale)
                                        LinuxHint.WAITING ->
                                            stringResource(R.string.preview_frame_waiting)
                                        LinuxHint.NOT_RUNNING ->
                                            stringResource(R.string.preview_hint_linux)
                                    }
                                }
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
                                        // Mandate: explicit guest-session
                                        // lease first, then the desktop chain
                                        // (Xvfb `:1 -screen 0 1280x720x24` +
                                        // openbox + `test -S /tmp/.X11-unix/X1`
                                        // inside SandboxSupervisor.startDesktop).
                                        SandboxRuntime.ensureGuestSession()
                                        val result = SandboxRuntime.ensureDesktop()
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

    // P2 B4: 1-tap fullscreen — the frame stretches edge-to-edge with a
    // floating Exit pill + Emergency Stop; TapBus indicator attached.
    val fullFrame = frame
    if (fullscreen && fullFrame != null) {
        Dialog(
            onDismissRequest = { fullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.TopStart,
            ) {
                Image(
                    bitmap = fullFrame,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                )
                TapBusOverlay(surface = state.surface, bitmap = fullFrame)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = true,
                        onClick = { fullscreen = false },
                        label = { Text(stringResource(R.string.preview_exit)) },
                    )
                    FilterChip(
                        selected = false,
                        onClick = onEmergencyStop,
                        label = { Text(stringResource(R.string.preview_emergency)) },
                        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            labelColor = MaterialTheme.colorScheme.error,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * P2 B4: the TapBus tap indicator — shared by the sheet frame and the
 * fullscreen overlay so the AI-tap feedback never disappears.
 */
@Composable
private fun TapBusOverlay(
    surface: SpectatorState.Surface,
    bitmap: ImageBitmap,
) {
    var tap by remember { mutableStateOf<TapBus.TapEvent?>(null) }
    var tapTick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        TapBus.events.collect { event ->
            tap = event
            tapTick++
        }
    }
    LaunchedEffect(tapTick) {
        val shown = tap ?: return@LaunchedEffect
        delay(700)
        if (tap == shown) tap = null
    }
    val tapEvent = tap ?: return
    Canvas(modifier = Modifier.fillMaxSize()) {
        val fx = if (surface == SpectatorState.Surface.LINUX) {
            (tapEvent.x / 1280f).coerceIn(0f, 1f)
        } else {
            (tapEvent.x / bitmap.width.toFloat()).coerceIn(0f, 1f)
        }
        val fy = if (surface == SpectatorState.Surface.LINUX) {
            (tapEvent.y / 720f).coerceIn(0f, 1f)
        } else {
            (tapEvent.y / bitmap.height.toFloat()).coerceIn(0f, 1f)
        }
        val center = androidx.compose.ui.geometry.Offset(
            size.width * fx,
            size.height * fy,
        )
        val radius = 16.dp.toPx()
        drawCircle(
            color = Color.White.copy(alpha = 0.9f),
            radius = radius,
            center = center,
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.75f),
            radius = radius * 0.45f,
            center = center,
        )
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

/** P1.6-b3: frame plus the EXACT failure reason (never a guess). */
private data class LinuxFrame(val bitmap: Bitmap?, val error: String?)

/** Poll source: Xvfb framebuffer through the shared DesktopCapture path. */
private suspend fun fetchLinuxFrame(context: Context): LinuxFrame = try {
    val engine = SandboxRuntime.state.value.engine
        ?: return LinuxFrame(null, "sandbox engine is not ready yet")
    val outcome = DesktopCapture.captureDetailed(SandboxPaths.from(context), engine, 800)
    val png = outcome.png
        ?: return LinuxFrame(null, outcome.error ?: "frame capture failed")
    val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size)
        ?: return LinuxFrame(null, "decoded frame was empty")
    LinuxFrame(bitmap, null)
} catch (error: Exception) {
    LinuxFrame(null, error.message ?: error::class.java.simpleName)
}

private fun Long.toClockTime(): String {
    if (this <= 0L) return "--:--:--"
    val formatter = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
    return formatter.format(java.util.Date(this))
}
