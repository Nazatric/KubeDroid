package dev.nazatric.kubedroid.gui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.TextView
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.net.Socket

private enum class PreviewMode { DESKTOP, WEB }
private enum class PointerMode { TOUCH, TRACKPAD }

@Composable
fun ScreenPreview(
    controller: GuiDesktopController,
    workspaceDirectory: File,
    linuxInstalled: Boolean,
    onGoToTerminal: () -> Unit,
    onInstallDesktop: suspend ((String) -> Unit) -> Pair<Boolean, String>,
    onFullscreenChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    var mode by remember { mutableStateOf(PreviewMode.DESKTOP) }
    var status by remember { mutableStateOf(GuiDesktopStatus()) }
    var busy by remember { mutableStateOf(false) }
    var startJob by remember { mutableStateOf<Job?>(null) }
    var installJob by remember { mutableStateOf<Job?>(null) }
    var installOutput by remember { mutableStateOf("") }
    var startDetails by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var resumeCount by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumeCount++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var fullscreen by remember { mutableStateOf(false) }
    var portrait by remember { mutableStateOf(true) }
    var detailsExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var availablePorts by remember { mutableStateOf(emptyList<Int>()) }
    var webAddress by remember { mutableStateOf("http://127.0.0.1:3000") }
    var loadedWebAddress by remember { mutableStateOf<String?>(null) }
    var webError by remember { mutableStateOf(false) }
    var externalUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(controller, refreshKey, linuxInstalled, mode, resumeCount) {
        if (linuxInstalled) {
            status = controller.refreshStatus()
            availablePorts = controller.ports(status.port)
        }
    }
    LaunchedEffect(fullscreen) { onFullscreenChanged(fullscreen) }
    Column(
        modifier.fillMaxSize().background(colors.canvas).imePadding()
            .padding(horizontal = if (fullscreen) 0.dp else 16.dp),
    ) {
        if (!fullscreen) Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(PreviewMode.DESKTOP to "Desktop", PreviewMode.WEB to "Web").forEach { (entry, label) ->
                    Surface(
                        Modifier.weight(1f).height(48.dp).tactileClickable { mode = entry },
                        color = if (mode == entry) colors.accent else colors.surfaceLow,
                        shape = WorkspaceShapes.pill,
                    ) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(label, color = if (mode == entry) colors.onAccent else colors.textPrimary, maxLines = 1, softWrap = false) } }
                }
            }
            PreviewIconButton("Refresh") { refreshKey++ }
            PreviewIconButton(if (fullscreen) "Exit full screen" else "Full screen") { fullscreen = !fullscreen }
        }
        if (fullscreen) Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.End) {
            ExitFullscreenPill { fullscreen = false }
        }
        when (mode) {
            PreviewMode.DESKTOP -> {
                val client = controller.currentClient()
                val connectionState by (client?.state ?: remember { kotlinx.coroutines.flow.MutableStateFlow<GuiConnectionState>(GuiConnectionState.DISCONNECTED) }).collectAsState()
                val frame by (client?.frameState ?: remember { kotlinx.coroutines.flow.MutableStateFlow(GuiFrameSnapshot()) }).collectAsState()
                if (!linuxInstalled) CalmState("Set up Linux first", "The desktop runs inside Linux.", "Go to Terminal", onGoToTerminal)
                else if (!status.installed && busy) {
                    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        CalmLoading("Installing desktop packages...", Modifier.fillMaxWidth())
                        if (installOutput.isNotBlank()) Text(installOutput, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                        TextButton(onClick = { installJob?.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel installation") }
                    }
                }
                else if (!status.installed) CalmState("Set up Desktop", "View Linux apps right here.", "Install") {
                    busy = true
                    error = null
                    installOutput = ""
                    installJob = scope.launch {
                        try {
                            val result = onInstallDesktop { line -> installOutput = line.take(240) }
                            if (!result.first) error = result.second.ifBlank { "Could not install desktop packages." }
                            refreshKey++
                            if (result.first) {
                                installOutput = ""
                                status = status.copy(installed = true, running = false, port = null)
                                kotlinx.coroutines.yield()
                                startDetails = ""
                                val started = controller.startOnDesktopEntry(if (portrait) 768 else 1280, if (portrait) 1024 else 720)
                                started?.onFailure { failure ->
                                    error = "Desktop could not start. Check details or retry."
                                    startDetails = controller.lastStartLog().ifBlank { failure.message.orEmpty() }
                                }
                                status = controller.status()
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            error = if (status.installed) "Desktop startup was cancelled." else "Desktop package installation was cancelled."
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "Could not install desktop packages."
                        } finally {
                            busy = false
                            installJob = null
                        }
                    }
                }
                else if (status.running && connectionState == GuiConnectionState.CONNECTED && frame.width > 0) {
                    DesktopCanvas(
                        frame = frame,
                        pointerModeDefault = PointerMode.TOUCH,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onPointer = { mask, x, y -> client?.pointer(mask, x, y) },
                        onKey = { down, key -> client?.key(down, key) },
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        listOf("terminal" to "Terminal", "browser" to "Browser", "files" to "Files").forEach { (app, label) ->
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        val (ok, output) = controller.launchQuickApp(app)
                                        error = if (ok) null else output.ifBlank { "Could not open $label" }
                                    }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text(label, maxLines = 1, softWrap = false) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(onClick = {
                            val target = File(workspaceDirectory, ".kubedroid/gui-latest.png")
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { client?.saveScreenshotToWorkspace(target) }
                                if (result?.isSuccess == true) {
                                    error = "Saved"
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    launch { delay(120); haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
                                } else error = result?.exceptionOrNull()?.message ?: "No desktop image"
                            }
                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Save") }
                        TextButton(onClick = {
                            controller.markStoppedByUser()
                            scope.launch {
                                try {
                                    controller.stop()
                                    status = controller.status()
                                    error = null
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = failure.message ?: "Could not stop desktop. Try again."
                                }
                            }
                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Stop") }
                    }
                    error?.let { Text(it, color = colors.textSecondary, modifier = Modifier.padding(bottom = 6.dp)) }
                } else if (busy || connectionState == GuiConnectionState.CONNECTING) {
                    CalmLoading("Starting desktop...", Modifier.fillMaxWidth().weight(1f))
                    OutlinedButton(onClick = {
                        startJob?.cancel()
                        installJob?.cancel()
                        startJob = null
                        error = null
                        detailsExpanded = false
                        busy = false
                        scope.launch { status = controller.refreshStatus() }
                    }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) { Text("Cancel") }
                } else if (error != null || connectionState is GuiConnectionState.ERROR) {
                    Column(Modifier.fillMaxSize().padding(24.dp).clip(WorkspaceShapes.panel).background(colors.surface).border(1.dp, colors.danger, WorkspaceShapes.panel).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WorkspaceIconView(WorkspaceIcons.WarningCircle, "Desktop error", tint = colors.danger)
                            Text("Desktop not ready", color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
                        }
                        Text(error ?: "Desktop could not start. Check details or retry.", Modifier.padding(top = 8.dp), color = colors.textSecondary, maxLines = 2)
                        Button(onClick = {
                            busy = true
                            error = null
                            startJob = scope.launch {
                                try {
                                    val result = controller.start(if (portrait) 768 else 1280, if (portrait) 1024 else 720)
                                    result.onFailure { error = it.message ?: "Desktop could not start. Check details or retry."; startDetails = controller.lastStartLog() }
                                    status = controller.status()
                                } finally { busy = false }
                            }
                        }, Modifier.padding(top = 12.dp).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) { Text("Retry") }
                        TextButton(onClick = { detailsExpanded = !detailsExpanded }, Modifier.heightIn(min = 48.dp)) { Text(if (detailsExpanded) "Hide details" else "Details") }
                        if (detailsExpanded) Text(
                            startDetails.ifBlank { "No diagnostic details." },
                            color = colors.textMuted,
                            maxLines = 8,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("Desktop ready", color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
                        Text("Choose a screen size.", Modifier.padding(top = 8.dp), color = colors.textSecondary)
                        Surface(
                            Modifier.padding(top = 16.dp).height(44.dp),
                            color = colors.surfaceLow,
                            shape = WorkspaceShapes.pill,
                        ) {
                            Row(Modifier.padding(horizontal = 3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                listOf(true to "Portrait", false to "Landscape").forEach { (isPortrait, label) ->
                                    Box(
                                        Modifier.height(44.dp).clip(WorkspaceShapes.pill)
                                            .background(if (portrait == isPortrait) colors.accent else colors.surfaceLow)
                                            .tactileClickable { portrait = isPortrait }
                                            .padding(horizontal = 14.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(label, color = if (portrait == isPortrait) colors.onAccent else colors.textPrimary, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                        Button(onClick = {
                            busy = true; error = null; startDetails = ""
                            startJob = scope.launch {
                                try {
                                    val result = controller.start(if (portrait) 768 else 1280, if (portrait) 1024 else 720)
                                    result.onFailure { error = it.message ?: "Desktop could not start. Check details or retry."; startDetails = controller.lastStartLog() }
                                    status = controller.status()
                                } finally { busy = false }
                            }
                        }, Modifier.padding(top = 14.dp).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) { Text("Start Desktop") }
                    }
                }
            }
            PreviewMode.WEB -> {
                OutlinedTextField(
                    value = webAddress,
                    onValueChange = { webAddress = it },
                    modifier = Modifier.fillMaxWidth().imePadding(),
                    singleLine = true,
                    label = { Text("Port or localhost URL") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
                LazyRow(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    item {
                        Button(onClick = {
                            val safe = LocalWebPreviewSecurity.normalizeUrl(webAddress)
                            if (safe == null) webError = true else {
                                webAddress = safe; loadedWebAddress = safe; webError = false
                                scope.launch { webError = !probeLoopback(safe) }
                            }
                        }, modifier = Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) { Text("Go") }
                    }
                    item {
                        OutlinedButton(
                            onClick = {
                                LocalWebPreviewSecurity.normalizeUrl(webAddress)?.let { safe ->
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe))) }
                                        .onFailure { webError = true }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Open in browser", maxLines = 1, softWrap = false) }
                    }
                    items(availablePorts) { port ->
                        Surface(Modifier.heightIn(min = 48.dp).tactileClickable {
                            webAddress = "http://127.0.0.1:$port"; loadedWebAddress = webAddress; webError = false
                        }, color = colors.surfaceLow, shape = WorkspaceShapes.pill) {
                            Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(":$port", color = colors.textPrimary) }
                        }
                    }
                }
                if (loadedWebAddress != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { loadedWebAddress = null; webError = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Edit address") }
                }
                if (externalUrl != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("This link is outside localhost.", Modifier.weight(1f), color = colors.textSecondary)
                    TextButton(onClick = {
                        externalUrl?.let { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { webError = true } }
                        externalUrl = null
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open in browser") }
                }
                if (webError) CalmState("Nothing on ${webAddress.substringAfterLast(':').substringBefore('/')}", "Start a web server in Terminal, then retry.", "Retry") {
                    loadedWebAddress = LocalWebPreviewSecurity.normalizeUrl(webAddress); webError = false
                }
                else if (loadedWebAddress != null) {
                    AndroidView<android.view.View>(
                        modifier = Modifier.fillMaxSize().clip(WorkspaceShapes.panel),
                        factory = { viewContext ->
                            try { WebView(viewContext).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val url = request.url.toString()
                                    if (LocalWebPreviewSecurity.isAllowedUrl(url)) return false
                                    externalUrl = url
                                    return true
                                }
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                    val url = request.url.toString()
                                    if (LocalWebPreviewSecurity.isAllowedUrl(url)) return null
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                    if (request.isForMainFrame) webError = true
                                }
                                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                    if (request.isForMainFrame && response.statusCode >= 400) webError = true
                                }
                                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                    webError = true
                                    return true
                                }
                            }
                            tag = ""
                        } } catch (_: Exception) {
                            webError = true
                            TextView(viewContext).apply {
                                text = "Web preview is unavailable."
                                setTextColor(colors.textSecondary.toArgb())
                            }
                        } },
                        update = { view ->
                            val webView = view as? WebView
                            if (webView != null && webView.tag != loadedWebAddress) {
                                val safe = loadedWebAddress?.let(LocalWebPreviewSecurity::normalizeUrl)
                                if (safe != null) {
                                    runCatching { webView.tag = safe; webView.loadUrl(safe) }
                                        .onFailure { webError = true }
                                } else webError = true
                            }
                        },
                    )
                } else CalmState("Open a local page", "Enter a port to preview it.", "Retry") { loadedWebAddress = LocalWebPreviewSecurity.normalizeUrl(webAddress) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopCanvas(
    frame: GuiFrameSnapshot,
    pointerModeDefault: PointerMode,
    modifier: Modifier,
    onPointer: (Int, Int, Int) -> Unit,
    onKey: (Boolean, Int) -> Unit,
) {
    val colors = WorkspaceThemeColors
    var pointerMode by remember { mutableStateOf(pointerModeDefault) }
    var cursorX by remember { mutableFloatStateOf(0f) }
    var cursorY by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        zoom = (zoom * zoomChange).coerceIn(1f, 3f)
        panX += panChange.x
        panY += panChange.y
    }
    var indicatorX by remember { mutableFloatStateOf(0f) }
    var indicatorY by remember { mutableFloatStateOf(0f) }
    val indicator = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val haptics = LocalHapticFeedback.current
    val keyboardFocus = remember { FocusRequester() }
    var keyboardOpen by remember { mutableStateOf(false) }
    var keyboardText by remember { mutableStateOf("") }
    val bitmap = remember(frame.generation, frame.width, frame.height) {
        val expectedPixels = frame.width.toLong() * frame.height.toLong()
        if (isSupportedGuiFrame(frame.width, frame.height) && frame.argb.size.toLong() == expectedPixels) {
            runCatching { Bitmap.createBitmap(frame.argb, frame.width, frame.height, Bitmap.Config.ARGB_8888) }.getOrNull()
        } else null
    }
    DisposableEffect(bitmap) { onDispose { bitmap?.recycle() } }
    fun sendKey(keysym: Int) { onKey(true, keysym); onKey(false, keysym) }
    fun forwardText(value: String) {
        var prefix = 0
        while (prefix < keyboardText.length && prefix < value.length && keyboardText[prefix] == value[prefix]) prefix++
        repeat(keyboardText.length - prefix) { sendKey(0xff08) }
        value.drop(prefix).forEach { character -> RfbProtocolCodec.charAndKeyToX11Keysym(character)?.let(::sendKey) }
        keyboardText = value.takeLast(256)
    }
    fun toDesktop(x: Float, y: Float, width: Float, height: Float): Pair<Int, Int> {
        val frameWidth = frame.width.coerceAtLeast(1)
        val frameHeight = frame.height.coerceAtLeast(1)
        val baseX = ((x - width / 2f - panX) / zoom) + width / 2f
        val baseY = ((y - height / 2f - panY) / zoom) + height / 2f
        val ratio = minOf(width / frameWidth, height / frameHeight)
        if (!ratio.isFinite() || ratio <= 0f) return 0 to 0
        val drawnWidth = frameWidth * ratio; val drawnHeight = frameHeight * ratio
        val left = (width - drawnWidth) / 2f; val top = (height - drawnHeight) / 2f
        return (((baseX - left) / ratio).toInt().coerceIn(0, frameWidth - 1)) to (((baseY - top) / ratio).toInt().coerceIn(0, frameHeight - 1))
    }
    Box(modifier.background(colors.canvas)) {
        Canvas(
            Modifier.fillMaxSize()
                .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = panX, translationY = panY)
                .transformable(transformState)
                .pointerInput(frame, pointerMode) {
                    detectTapGestures(onLongPress = { point ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        val (x, y) = toDesktop(point.x, point.y, size.width.toFloat(), size.height.toFloat())
                        if (pointerMode == PointerMode.TOUCH) { onPointer(2, x, y); onPointer(0, x, y) }
                        else { onPointer(1, cursorX.toInt(), cursorY.toInt()); onPointer(0, cursorX.toInt(), cursorY.toInt()) }
                    }, onTap = { point ->
                        val (x, y) = toDesktop(point.x, point.y, size.width.toFloat(), size.height.toFloat())
                        if (pointerMode == PointerMode.TOUCH) {
                            onPointer(1, x, y); onPointer(0, x, y)
                            indicatorX = point.x; indicatorY = point.y
                            scope.launch { indicator.snapTo(0f); indicator.animateTo(1f, tween(320)) }
                        } else { cursorX = x.toFloat(); cursorY = y.toFloat(); onPointer(1, x, y); onPointer(0, x, y) }
                    })
                }
                .pointerInput(frame, pointerMode) {
                    detectDragGestures(onDragStart = { point ->
                        val (x, y) = toDesktop(point.x, point.y, size.width.toFloat(), size.height.toFloat())
                        if (pointerMode == PointerMode.TOUCH) onPointer(1, x, y) else { cursorX = x.toFloat(); cursorY = y.toFloat() }
                    }, onDrag = { change, _ ->
                        val (x, y) = toDesktop(change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat())
                        cursorX = x.toFloat(); cursorY = y.toFloat()
                        onPointer(if (pointerMode == PointerMode.TOUCH) 1 else 0, x, y)
                    }, onDragEnd = { onPointer(0, cursorX.toInt(), cursorY.toInt()) })
                },
        ) {
            bitmap?.let { image ->
                val scale = minOf(size.width / image.width.toFloat(), size.height / image.height.toFloat())
                val width = (image.width * scale).toInt(); val height = (image.height * scale).toInt()
                drawImage(image.asImageBitmap(), dstOffset = IntOffset((size.width.toInt() - width) / 2, (size.height.toInt() - height) / 2), dstSize = IntSize(width, height))
            }
            if (pointerMode == PointerMode.TOUCH && indicator.value < 1f) drawCircle(colors.accent, radius = 14.dp.toPx() + 20.dp.toPx() * indicator.value, center = androidx.compose.ui.geometry.Offset(indicatorX, indicatorY), alpha = 1f - indicator.value, style = Stroke(2.dp.toPx()))
            if (pointerMode == PointerMode.TRACKPAD) {
                val scale = minOf(size.width / frame.width.coerceAtLeast(1).toFloat(), size.height / frame.height.coerceAtLeast(1).toFloat())
                val left = (size.width - frame.width * scale) / 2f
                val top = (size.height - frame.height * scale) / 2f
                val cursor = androidx.compose.ui.geometry.Offset(left + cursorX * scale, top + cursorY * scale)
                val tip = 18.dp.toPx()
                val pointerArrow = Path().apply {
                    moveTo(cursor.x, cursor.y)
                    lineTo(cursor.x, cursor.y + tip)
                    lineTo(cursor.x + tip * 0.35f, cursor.y + tip * 0.68f)
                    lineTo(cursor.x + tip * 0.68f, cursor.y + tip * 1.1f)
                    lineTo(cursor.x + tip * 0.9f, cursor.y + tip * 0.95f)
                    lineTo(cursor.x + tip * 0.58f, cursor.y + tip * 0.58f)
                    close()
                }
                drawPath(pointerArrow, colors.accent)
            }
        }
        if (keyboardOpen) Surface(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 68.dp).fillMaxWidth().padding(horizontal = 12.dp),
            color = colors.surface,
            shape = WorkspaceShapes.composer,
        ) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf("Left", "Up", "Down", "Right").forEach { key ->
                        TextButton(
                            onClick = { RfbProtocolCodec.charAndKeyToX11Keysym(null, key)?.let(::sendKey) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text(key) }
                    }
                }
                BasicTextField(
                    value = keyboardText,
                    onValueChange = ::forwardText,
                    modifier = Modifier.fillMaxWidth().padding(12.dp).focusRequester(keyboardFocus),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { sendKey(0xff0d); keyboardText = ""; keyboardOpen = false; keyboardController?.hide() }),
                    decorationBox = { inner ->
                        Box { if (keyboardText.isEmpty()) Text("Type for Linux", color = colors.textMuted); inner() }
                    },
                )
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { pointerMode = PointerMode.TOUCH }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Touch") }
            TextButton(onClick = { pointerMode = PointerMode.TRACKPAD }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Trackpad") }
            TextButton(onClick = {
                keyboardOpen = true
                scope.launch { delay(100); runCatching { keyboardFocus.requestFocus() } }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Keyboard") }
        }
    }
}

@Composable
private fun ExitFullscreenPill(onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Surface(
        Modifier.heightIn(min = 48.dp).tactileClickable(onClick = onClick)
            .semantics { contentDescription = "Exit full screen" },
        color = colors.surface.copy(alpha = 0.82f),
        shape = WorkspaceShapes.pill,
    ) {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text("Exit", color = colors.textPrimary)
        }
    }
}

@Composable
private fun PreviewIconButton(label: String, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Surface(Modifier.size(48.dp).tactileClickable(onClick = onClick).semantics { contentDescription = label }, color = colors.surfaceLow, shape = WorkspaceShapes.pill) {
        Box(contentAlignment = Alignment.Center) {
            if (label == "Refresh") WorkspaceIconView(WorkspaceIcons.ArrowClockwise, label)
            else Text(when (label) { "Full screen" -> "Full"; "Exit full screen" -> "Exit"; "Open in browser" -> "Open"; else -> label }, color = colors.textPrimary)
        }
    }
}

@Composable
private fun CalmState(title: String, message: String, action: String, onAction: () -> Unit) {
    val colors = WorkspaceThemeColors
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
        Text(message, Modifier.padding(top = 8.dp), color = colors.textSecondary)
        Button(onClick = onAction, modifier = Modifier.padding(top = 14.dp).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) { Text(action) }
    }
}

@Composable
private fun CalmLoading(message: String, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(color = colors.accent)
        Text(message, Modifier.padding(top = 12.dp), color = colors.textSecondary)
    }
}

private suspend fun probeLoopback(url: String): Boolean = withContext(Dispatchers.IO) {
    val safe = LocalWebPreviewSecurity.normalizeUrl(url) ?: return@withContext false
    val uri = Uri.parse(safe)
    runCatching { Socket().use { it.connect(InetSocketAddress(uri.host, uri.port), 700) } }.isSuccess
}
