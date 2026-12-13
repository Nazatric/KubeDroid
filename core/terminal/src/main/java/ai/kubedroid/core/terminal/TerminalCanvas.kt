package ai.kubedroid.core.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.johnan.terminal.core.MouseTrackingMode
import com.johnan.terminal.core.TerminalCell
import com.johnan.terminal.core.TerminalColor
import com.johnan.terminal.core.TerminalScreenState
import ai.kubedroid.core.design.R as DesignR
import kotlinx.coroutines.launch

/**
 * Touch renderer for a [TerminalSession]: OLED-black canvas, JetBrains
 * Mono cells, pinch zoom (8–20sp, persisted → grid resize → TIOCSWINSZ),
 * tap → SGR 1006, swipe → wheel (mouse mode) or scrollback (else).
 *
 * Draw model: styled runs per row measured through the text measurer —
 * redraw is output-driven (screenState/scroll/zoom), not a free-running
 * frame loop.
 */
@Composable
fun TerminalCanvas(
    session: TerminalSession,
    modifier: Modifier = Modifier,
    onOpenUrl: ((String) -> Unit)? = null,
) {
    val state by session.emulator.screenState.collectAsState()
    val context = LocalContext.current
    val openUrl by rememberUpdatedState(onOpenUrl)
    val prefs = remember { TerminalFontPrefs(context) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var fontSizeSp by remember { mutableFloatStateOf(TerminalLayout.DEFAULT_FONT_SP) }
    LaunchedEffect(Unit) {
        fontSizeSp = TerminalLayout.clampFontSp(prefs.currentFontSizeSp())
    }
    LaunchedEffect(fontSizeSp) {
        runCatching { prefs.setFontSizeSp(fontSizeSp) }
    }

    val mono = remember {
        FontFamily(
            Font(DesignR.font.jetbrainsmono_regular, FontWeight.Normal),
            Font(DesignR.font.jetbrainsmono_bold, FontWeight.Bold),
        )
    }
    val textMeasurer = rememberTextMeasurer()
    val regularStyle = remember(fontSizeSp, mono) {
        TextStyle(fontFamily = mono, fontSize = fontSizeSp.sp, color = Color.White)
    }
    val boldStyle = remember(regularStyle) {
        regularStyle.copy(fontWeight = FontWeight.Bold)
    }
    // Cell metrics from a single "M" measurement (monospace ⇒ uniform grid).
    val cellMetrics = remember(textMeasurer, regularStyle, boldStyle) {
        val normal = textMeasurer.measure("M", regularStyle).size
        val bold = textMeasurer.measure("M", boldStyle).size
        CellMetrics(
            width = maxOf(normal.width, bold.width).toFloat(),
            height = maxOf(normal.height, bold.height).toFloat(),
        )
    }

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

    fun onWheelNotch(sequence: String) {
        val mouseOn = state.sgrMouseModeEnabled &&
            state.mouseTrackingMode != MouseTrackingMode.None
        if (mouseOn) {
            sendInput(sequence)
        } else {
            val up = sequence == TouchInput.encodeWheelUp()
            scrollOffset = TerminalLayout.clampScroll(
                scrollOffset + if (up) 1 else -1,
                scrollbackRows,
            )
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewport = it }
            // Tap: SGR 1006 press+release when the TUI asked for mouse
            // reporting; otherwise pin the scrollback to the live screen.
            .pointerInput(session, grid, state.sgrMouseModeEnabled, state.mouseTrackingMode) {
                detectTapGestures { position ->
                    val cell = TerminalLayout.cellAt(
                        x = position.x,
                        y = position.y,
                        cellWidthPx = cellMetrics.width,
                        cellHeightPx = cellMetrics.height,
                        cols = grid.cols,
                        rows = grid.rows,
                    ) ?: return@detectTapGestures
                    // Tap-to-open: an OSC 8 hyperlink or a printed URL
                    // under the finger wins over SGR reporting (OAuth
                    // device URLs must be tappable inside the TUI).
                    val url = session.urlAt(cell.row, cell.col)
                    if (url != null) {
                        openUrl.value?.invoke(url)
                        return@detectTapGestures
                    }
                    val mouseOn = state.sgrMouseModeEnabled &&
                        state.mouseTrackingMode != MouseTrackingMode.None
                    if (mouseOn) {
                        TouchInput.encodeTap(cell.row.toFloat(), cell.col.toFloat(), grid.rows, grid.cols)
                            ?.let(::sendInput)
                        TouchInput.encodeRelease(cell.row.toFloat(), cell.col.toFloat(), grid.rows, grid.cols)
                            ?.let(::sendInput)
                    } else {
                        scrollOffset = 0
                    }
                }
            }
            // Swipe: wheel notches in mouse mode, scrollback otherwise.
            .pointerInput(session, grid) {
                var encoder: SwipeWheelEncoder? = null
                detectDragGestures(
                    onDragStart = { offset ->
                        encoder = SwipeWheelEncoder(
                            slopPx = with(density) { 16.dp.toPx() },
                            cellHeightPx = cellMetrics.height,
                        ).also { it.onTouchDown(offset.x, offset.y) }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        encoder?.onTouchMove(change.position.x, change.position.y)
                            ?.forEach(::onWheelNotch)
                    },
                    onDragEnd = { encoder?.onTouchUp() },
                    onDragCancel = { encoder = null },
                )
            }
            // Pinch zoom: 8–20sp persisted, feeding the resize effect.
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    if (zoom != 1f) {
                        fontSizeSp = TerminalLayout.clampFontSp(fontSizeSp * zoom)
                    }
                }
            },
    ) {
        val visibleRows = windowRows(state, grid.rows, scrollOffset)
        visibleRows.forEachIndexed { index, row ->
            drawRow(
                row = row,
                screenRow = index,
                state = state,
                cellMetrics = cellMetrics,
                grid = grid,
                textMeasurer = textMeasurer,
                regularStyle = regularStyle,
                boldStyle = boldStyle,
                scrollAtBottom = scrollOffset == 0,
            )
        }
    }
}

private data class CellMetrics(val width: Float, val height: Float)

/** Live rows + scrollback window ending [scrollOffset] rows above bottom. */
private fun windowRows(
    state: TerminalScreenState,
    visible: Int,
    scrollOffset: Int,
): List<Array<TerminalCell>> {
    if (visible <= 0) return emptyList()
    val full = if (state.scrollback.isEmpty()) {
        state.rows
    } else {
        state.scrollback + state.rows
    }
    val offset = TerminalLayout.clampScroll(scrollOffset, state.scrollback.size)
    val end = (full.size - offset).coerceAtLeast(0)
    val start = (end - visible).coerceAtLeast(0)
    return full.subList(start, end)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRow(
    row: Array<TerminalCell>,
    screenRow: Int,
    state: TerminalScreenState,
    cellMetrics: CellMetrics,
    grid: TerminalGrid,
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    regularStyle: TextStyle,
    boldStyle: TextStyle,
    scrollAtBottom: Boolean,
) {
    val top = screenRow * cellMetrics.height
    var runStart = 0
    while (runStart < row.size) {
        val head = row[runStart]
        var runEnd = runStart + 1
        while (runEnd < row.size && sameStyle(head, row[runEnd])) runEnd++
        val runText = buildString(runEnd - runStart) {
            for (i in runStart until runEnd) append(row[i].char)
        }
        val reversed = head.reverse
        val fgRgb = TerminalColor.toRgbInt(
            terminalColor = if (reversed) head.backgroundColor else head.foregroundColor,
            palette = null,
            isDark = true,
            isBackground = reversed,
        )
        val bgRgb = TerminalColor.toRgbInt(
            terminalColor = if (reversed) head.foregroundColor else head.backgroundColor,
            palette = null,
            isDark = true,
            isBackground = !reversed,
        )
        val style = if (head.bold) boldStyle else regularStyle
        val fg = if (fgRgb == TerminalColor.TRANSPARENT_RGB) {
            Color(0xE0, 0xE0, 0xE0)
        } else {
            Color(fgRgb or 0xFF000000.toInt())
        }
        if (bgRgb != TerminalColor.TRANSPARENT_RGB) {
            drawRect(
                color = Color(bgRgb or 0xFF000000.toInt()),
                topLeft = Offset(runStart * cellMetrics.width, top),
                size = Size((runEnd - runStart) * cellMetrics.width, cellMetrics.height),
            )
        }
        val layout = textMeasurer.measure(
            text = runText,
            style = style.copy(color = if (head.dim) fg.copy(alpha = 0.6f) else fg),
        )
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(runStart * cellMetrics.width, top),
        )
        if (head.underline) {
            drawLine(
                color = fg,
                start = Offset(runStart * cellMetrics.width, top + cellMetrics.height - 1.5f),
                end = Offset(runEnd * cellMetrics.width, top + cellMetrics.height - 1.5f),
                strokeWidth = 1.5f,
            )
        }
        runStart = runEnd
    }

    // Block cursor on the live screen only.
    if (scrollAtBottom && state.cursorVisible &&
        screenRow == state.cursorRow && state.cursorCol in 0 until grid.cols
    ) {
        val left = state.cursorCol * cellMetrics.width
        drawRect(
            color = Color.White.copy(alpha = 0.85f),
            topLeft = Offset(left, top),
            size = Size(cellMetrics.width, cellMetrics.height),
            style = Stroke(width = 2f),
        )
    }
}

private fun sameStyle(a: TerminalCell, b: TerminalCell): Boolean =
    a.foregroundColor == b.foregroundColor &&
        a.backgroundColor == b.backgroundColor &&
        a.bold == b.bold &&
        a.italic == b.italic &&
        a.underline == b.underline &&
        a.reverse == b.reverse &&
        a.dim == b.dim
