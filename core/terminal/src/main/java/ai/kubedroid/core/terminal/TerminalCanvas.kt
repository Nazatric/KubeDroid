package ai.kubedroid.core.terminal

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.johnan.terminal.core.MouseTrackingMode
import ai.kubedroid.core.design.R as DesignR
import kotlinx.coroutines.launch

/**
 * Touch renderer for a [TerminalSession]: OLED-black canvas, JetBrains
 * Mono cells, pinch zoom (8–20sp, persisted → grid resize → TIOCSWINSZ),
 * tap → focus + IME + SGR 1006, drag/fling → wheel (mouse mode) or
 * smooth scrollback (else).
 *
 * Rendering is delegated to the native [TerminalCanvasView]
 * (hardware-accelerated `android.graphics.Canvas`, batched run
 * `drawText`, dirty-flag frame coalescing, 0 ms `ACTION_UP` taps) —
 * this composable owns only state (grid, font, scroll), the IME
 * bridge, and the callback policy (TapGuard, URL taps, SGR encode).
 *
 * Input bridge: a 1dp transparent [BasicTextField] overlays the canvas —
 * every tap runs [TerminalInputBridge.show] so the soft keyboard opens,
 * IME/hardware commits are reduced to exact PTY bytes by the bridge's
 * [ImeInputReducer], and [TapGuard] suppresses reflex double-taps from
 * reaching the TUI as double-clicks.
 */
@Composable
fun TerminalCanvas(
    session: TerminalSession,
    modifier: Modifier = Modifier,
    onOpenUrl: ((String) -> Unit)? = null,
    bridge: TerminalInputBridge = remember { TerminalInputBridge() },
) {
    val state by session.emulator.screenState.collectAsState()
    val context = LocalContext.current
    val openUrl = onOpenUrl
    val prefs = remember { TerminalFontPrefs(context) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val tapGuard = remember(session) { TapGuard() }
    SideEffect {
        bridge.onShowKeyboard = { keyboard?.show() }
        bridge.onHideKeyboard = { keyboard?.hide() }
    }

    var fontSizeSp by remember { mutableFloatStateOf(TerminalLayout.DEFAULT_FONT_SP) }
    var theme by remember { mutableStateOf(TerminalTheme.OLED) }
    LaunchedEffect(Unit) {
        fontSizeSp = TerminalLayout.clampFontSp(prefs.currentFontSizeSp())
    }
    // Live palette: Appearance theme chips write this store, so the
    // canvas repaints the moment a chip is tapped.
    LaunchedEffect(Unit) {
        prefs.themeIdFlow.collect { id -> theme = TerminalTheme.fromId(id) }
    }
    LaunchedEffect(fontSizeSp) {
        runCatching { prefs.setFontSizeSp(fontSizeSp) }
    }

    // Cell metrics from one "M" measurement on the SAME paints the
    // native view draws with (monospace ⇒ uniform grid, single source).
    val cellMetrics = remember(fontSizeSp, density, context) {
        val sizePx = with(density) { fontSizeSp.sp.toPx() }
        val regular = Paint().apply {
            // resources.getFont is API 26+ (our minSdk) — no androidx.core
            // dependency needed for the JetBrains Mono face.
            typeface = runCatching {
                context.resources.getFont(DesignR.font.jetbrainsmono_regular)
            }.getOrNull() ?: Typeface.MONOSPACE
            textSize = sizePx
        }
        val bold = Paint(regular).apply {
            typeface = Typeface.create(regular.typeface, Typeface.BOLD)
        }
        val fontMetrics = regular.fontMetrics
        CellMetrics(
            width = maxOf(regular.measureText("M"), bold.measureText("M")),
            height = fontMetrics.descent - fontMetrics.ascent,
        )
    }
    val fontSizePx = remember(fontSizeSp, density) { with(density) { fontSizeSp.sp.toPx() } }

    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var scrollOffset by remember { mutableIntStateOf(0) }
    val grid = TerminalLayout.gridFor(
        widthPx = viewport.width.toFloat(),
        heightPx = viewport.height.toFloat(),
        cellWidthPx = cellMetrics.width,
        cellHeightPx = cellMetrics.height,
    )

    // Font/viewport changes recalculate cols/rows → resize both the
    // emulator and the kernel (TIOCSWINSZ → guest SIGWINCH reflow).
    LaunchedEffect(grid.cols, grid.rows, session) {
        if (grid.cols > 0 && grid.rows > 0) {
            runCatching { session.resize(grid.rows, grid.cols) }
        }
    }

    // Keep scroll inside the live scrollback; new output pins to bottom
    // when already at the bottom.
    val scrollbackRows = state.scrollback.size
    LaunchedEffect(scrollbackRows, state.isCommandRunning) {
        val clamped = TerminalLayout.clampScroll(scrollOffset, scrollbackRows)
        if (clamped != scrollOffset) scrollOffset = clamped
    }

    fun sendInput(text: String) {
        scope.launch { runCatching { session.writeText(text) } }
    }

    // Any active mouse-tracking mode (?1000/?1002/?1003h) means the TUI
    // wants pointer events — SGR-1006 press/release + wheel,0 ms.
    val mouseOn = state.mouseTrackingMode != MouseTrackingMode.None
    val altOn = state.isAltScreen

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(theme.defaultBg)),
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { viewport = it },
            factory = { ctx -> TerminalCanvasView(ctx) },
            update = { view ->
                view.state = state
                view.grid = grid
                view.cellWidthPx = cellMetrics.width
                view.cellHeightPx = cellMetrics.height
                view.scrollOffset = scrollOffset
                view.fontSizePx = fontSizePx
                view.defaultBg = theme.defaultBg
                view.defaultFg = theme.defaultFg
                view.mouseReporting = mouseOn
                view.altScreen = altOn
                view.onTapCell = { row, col ->
                    // Tap-to-open: an OSC 8 hyperlink or a printed URL
                    // under the finger wins over SGR reporting (OAuth
                    // device URLs must be tappable inside the TUI).
                    val url = session.urlAt(row, col)
                    if (url != null) {
                        openUrl?.invoke(url)
                    } else if (tapGuard.forward(System.currentTimeMillis(), row, col)) {
                        if (mouseOn) {
                            // Device P0:0 ms SGR press+release at the
                            // exact1-based cell — the TUI (OpenCode
                            // /models rows) handles the click itself.
                            TouchInput.encodeTap(
                                row.toFloat(), col.toFloat(), grid.rows, grid.cols,
                            )?.let(::sendInput)
                            TouchInput.encodeRelease(
                                row.toFloat(), col.toFloat(), grid.rows, grid.cols,
                            )?.let(::sendInput)
                        } else {
                            scrollOffset = 0
                        }
                    }
                    // Smart IME (device bugs 03:36 + report bug 2):
                    // modal-list taps and scrolling must NOT force the
                    // keyboard open. The policy: mouse tracking OFF, a
                    // tap within 2 rows of the live cursor (OpenCode's
                    // "Ask anything…" prompt sits ~48–65% height, right
                    // at the cursor), or the strict bottom quarter.
                    // Away-from-cursor list taps keep it closed; the
                    // pinned ⌨ stays the instant toggle.
                    if (TerminalLayout.shouldOpenIme(
                            cursorRow = state.cursorRow,
                            tappedRow = row,
                            rows = grid.rows,
                            mouseTrackingOn = mouseOn,
                        )
                    ) {
                        bridge.show()
                    }
                }
                view.onWheel = { sequence -> sendInput(sequence) }
                view.onScrollCells = { cells ->
                    // Natural mobile direction (device bug 7): positive
                    // cells = finger UP = the view follows the content up
                    // → scrollOffset (rows above the bottom) SHRINKS.
                    scrollOffset = TerminalLayout.clampScroll(
                        scrollOffset - cells,
                        scrollbackRows,
                    )
                }
                view.onZoom = { factor ->
                    fontSizeSp = TerminalLayout.clampFontSp(fontSizeSp * factor)
                }
                // Every render input is bound above; one coalesced draw
                // per display refresh regardless of burst size.
                view.invalidateCoalesced()
            },
        )

        // Hidden IME bridge: focusable, transparent, 1dp — commits flow
        // through ImeInputReducer straight to the PTY as UTF-8 bytes.
        BasicTextField(
            value = bridge.imeValue,
            onValueChange = { raw ->
                // TextFieldValue spells it `composition` (nullable range).
                val composition = raw.composition
                val composing = composition != null && composition.start != composition.end
                val payload = bridge.reducer.onValueChange(raw.text, composing)
                if (!payload.isNullOrEmpty()) sendInput(payload)
                bridge.imeValue = if (composing) {
                    raw
                } else {
                    TextFieldValue(
                        text = bridge.reducer.sent,
                        selection = TextRange(bridge.reducer.sent.length),
                    )
                }
            },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(1.dp)
                .focusRequester(bridge.focusRequester)
                .onFocusChanged { focusState ->
                    if (!focusState.isFocused) bridge.onFocusLost()
                },
            textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
            cursorBrush = SolidColor(Color.Transparent),
            keyboardOptions = KeyboardOptions(
                // Termux/Horus standard: visible-password text class ⇒
                // TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                // with the suggestion strip off — every keystroke hits
                // the PTY immediately (no composing-bar buffering).
                // autoCorrect=false keeps the AUTO_CORRECT flag off, and
                // Compose already ORs IME_FLAG_NO_FULLSCREEN into
                // single-line EditorInfo (no extract/fullscreen UI).
                keyboardType = KeyboardType.PasswordVisible,
                autoCorrect = false,
                imeAction = ImeAction.None,
            ),
        )
    }
}

private data class CellMetrics(val width: Float, val height: Float)
