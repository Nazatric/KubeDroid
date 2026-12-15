package com.johnan.terminal.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe terminal emulator engine that processes byte/string output, executes
 * ANSI/VT escape sequences, manages screen buffers, and exposes reactive UI state.
 */
class TerminalEmulator(
    val config: TerminalConfig = TerminalConfig.DEFAULT,
    private val onOsc52WriteRequested: ((text: String, onConfirm: () -> Unit) -> Unit)? = null,
    private val logCallback: ((String) -> Unit)? = null,
    internal var onTerminalResponse: ((String) -> Unit)? = null,
) {
    @Deprecated(
        message = "Use primary constructor with TerminalConfig",
        replaceWith =
            ReplaceWith(
                expression =
                    "TerminalEmulator(" +
                        "TerminalConfig(initialRows = rows, initialCols = cols, osc52Policy = osc52Policy), " +
                        "onOsc52WriteRequested, logCallback, onTerminalResponse)",
                imports = ["com.johnan.terminal.core.TerminalConfig"],
            ),
    )
    constructor(
        rows: Int = 24,
        cols: Int = 80,
        osc52Policy: Osc52Policy = Osc52Policy.ASK,
        onOsc52WriteRequested: ((text: String, onConfirm: () -> Unit) -> Unit)? = null,
        logCallback: ((String) -> Unit)? = null,
        onTerminalResponse: ((String) -> Unit)? = null,
    ) : this(
        config =
            TerminalConfig(
                initialRows = rows,
                initialCols = cols,
                osc52Policy = osc52Policy,
            ),
        onOsc52WriteRequested = onOsc52WriteRequested,
        logCallback = logCallback,
        onTerminalResponse = onTerminalResponse,
    )

    val osc52Policy: Osc52Policy
        get() = config.osc52Policy

    private var screenBuffer =
        ScreenBuffer(
            initialRows = config.initialRows,
            initialCols = config.initialCols,
            maxScrollback = config.maxScrollback,
            maxImageMemoryBytes = config.maxImageMemoryBytes,
            autoWrapDefault = config.autoWrapDefault,
            tabStopInterval = config.tabStopInterval,
            graphemeClusteringDefault = config.graphemeClusteringDefault,
        )

    var applicationCursorKeysEnabled = false
        internal set

    var applicationKeypadModeEnabled = false
        internal set

    var originModeEnabled = false
        internal set

    var bracketedPasteModeEnabled = false
        internal set

    private var ansiParser = AnsiParser(this, screenBuffer, logCallback)
    private val mutex = Mutex()

    private var cachedScrollback: List<Array<TerminalCell>> = emptyList()
    private var cachedScrollbackVersion: Long = -1
    private var cachedPromptMarks: List<PromptMark> = emptyList()
    private var cachedPromptMarksVersion: Long = -1
    private var cachedImages: Map<Int, TerminalImage> = emptyMap()
    private var cachedPlacements: List<TerminalImagePlacement> = emptyList()
    private var cachedGraphicsVersion: Long = -1

    private val _screenState =
        MutableStateFlow(
            TerminalScreenState.from(
                buffer = screenBuffer,
                cursorBlinking = config.cursorBlinkingDefault,
            ),
        )
    val screenState: StateFlow<TerminalScreenState> = _screenState.asStateFlow()

    private val _windowTitle = MutableStateFlow<String?>(null)
    val windowTitle: StateFlow<String?> = _windowTitle.asStateFlow()

    private val windowTitleStack = ArrayDeque<String>()

    private val _currentWorkingDirectory = MutableStateFlow<String?>(null)
    val currentWorkingDirectory: StateFlow<String?> = _currentWorkingDirectory.asStateFlow()

    private val _lastExitCode = MutableStateFlow<Int?>(null)
    val lastExitCode: StateFlow<Int?> = _lastExitCode.asStateFlow()

    private val _isCommandRunning = MutableStateFlow(false)
    val isCommandRunning: StateFlow<Boolean> = _isCommandRunning.asStateFlow()

    private val _progress = MutableStateFlow<TerminalProgress?>(null)
    val progress: StateFlow<TerminalProgress?> = _progress.asStateFlow()

    internal fun updateProgress(progress: TerminalProgress?) {
        _progress.value = progress
    }

    val kittyKeyboardFlags: Int
        get() = screenBuffer.kittyKeyboardFlags

    val graphemeClusteringEnabled: Boolean
        get() = screenBuffer.graphemeClusteringEnabled

    var cursorBlinking = config.cursorBlinkingDefault
        internal set

    var cursorBlinkingOverride: Boolean? = null
        internal set

    var cursorShapeOverridden: Boolean = false
        internal set

    var invertScreenColors = false
        internal set

    var mouseTrackingMode = MouseTrackingMode.None
        internal set

    var sgrMouseModeEnabled = false
        internal set

    /** Live SGR-1006 extended mouse reporting (?1006h). */
    val isSgrMouseEnabled: Boolean get() = sgrMouseModeEnabled

    /** Live mouse tracking — any of ?1000/?1002/?1003h is active. */
    val isMouseTrackingEnabled: Boolean get() = mouseTrackingMode != MouseTrackingMode.None

    /** Live alternate screen state (?47/?1047/?1049h family). */
    val isAltScreen: Boolean get() = screenBuffer.alternateScreenActive

    var synchronizedOutputEnabled: Boolean = false
        internal set(value) {
            val wasEnabled = field
            field = value
            if (wasEnabled && !value) {
                updateScreenState()
            }
        }

    var focusReportingEnabled: Boolean = false
        internal set

    var themeReportingEnabled: Boolean = false
        internal set

    var isDarkTheme: Boolean = true
        internal set

    var pointerShape: TerminalPointerShape? = null
        internal set
    private val pointerShapeStack = ArrayDeque<TerminalPointerShape?>()

    internal fun updatePointerShape(shape: TerminalPointerShape?) {
        pointerShape = shape
    }

    internal fun pushPointerShape(shape: TerminalPointerShape?) {
        pointerShapeStack.addLast(pointerShape)
        pointerShape = shape
    }

    internal fun popPointerShape() {
        pointerShape = if (pointerShapeStack.isNotEmpty()) pointerShapeStack.removeLast() else null
    }

    var cursorShape: CursorShape = CursorShape.BLOCK
        internal set

    var headlessMode: Boolean = false

    var cellWidthPx: Int = 8
        internal set

    var cellHeightPx: Int = 16
        internal set

    var dynamicForegroundRgb: Int? = null
        internal set
    var dynamicBackgroundRgb: Int? = null
        internal set
    var dynamicCursorRgb: Int? = null
        internal set
    private val dynamicPaletteOverrides = IntArray(256) { -1 }

    fun getDynamicPaletteColor(index: Int): Int? =
        if (index in 0..255 && dynamicPaletteOverrides[index] != -1) {
            dynamicPaletteOverrides[index]
        } else {
            null
        }

    internal fun setDynamicPaletteColor(index: Int, rgb: Int) {
        if (index in 0..255) {
            dynamicPaletteOverrides[index] = rgb and 0xFFFFFF
        }
    }

    internal fun resetDynamicPaletteColor(index: Int? = null) {
        if (index == null) {
            dynamicPaletteOverrides.fill(-1)
        } else if (index in 0..255) {
            dynamicPaletteOverrides[index] = -1
        }
    }

    internal fun resetAllDynamicColors() {
        dynamicForegroundRgb = null
        dynamicBackgroundRgb = null
        dynamicCursorRgb = null
        dynamicPaletteOverrides.fill(-1)
    }

    fun getEffectiveForegroundRgb(palette: TerminalPalette = TerminalPalette.DEFAULT): Int =
        dynamicForegroundRgb ?: palette.foreground

    fun getEffectiveBackgroundRgb(palette: TerminalPalette = TerminalPalette.DEFAULT): Int =
        dynamicBackgroundRgb ?: palette.background

    fun getEffectiveCursorRgb(palette: TerminalPalette = TerminalPalette.DEFAULT): Int =
        dynamicCursorRgb ?: palette.cursor

    fun getEffectivePaletteRgb(index: Int, palette: TerminalPalette = TerminalPalette.DEFAULT): Int =
        getDynamicPaletteColor(index) ?: palette.getIndexedRgb(index)

    private val _clipboardEvents = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 1)
    val clipboardEvents: SharedFlow<String> = _clipboardEvents.asSharedFlow()

    internal fun copyToClipboard(text: String) {
        _clipboardEvents.tryEmit(text)
    }

    /**
     * Number of OSC 52 clipboard write requests received, regardless of [Osc52Policy].
     *
     * Lets consumers diff clipboard state between snapshots (see [copy]) without collecting [clipboardEvents].
     */
    var clipboardWriteCount: Long = 0
        private set

    /**
     * Payload of the most recent OSC 52 clipboard write request, regardless of [Osc52Policy], or null if none.
     */
    var lastClipboardWrite: String? = null
        private set

    internal fun handleOsc52Write(text: String) {
        clipboardWriteCount++
        lastClipboardWrite = text
        when (osc52Policy) {
            Osc52Policy.ALWAYS_ALLOW -> {
                copyToClipboard(text)
                logCallback?.invoke("OSC 52: Copied to clipboard (Policy: ALWAYS_ALLOW)")
            }
            Osc52Policy.ALWAYS_DENY -> {
                logCallback?.invoke("OSC 52: Write request ignored (Policy: ALWAYS_DENY)")
            }
            Osc52Policy.ASK -> {
                if (onOsc52WriteRequested != null) {
                    onOsc52WriteRequested.invoke(text) {
                        copyToClipboard(text)
                    }
                    logCallback?.invoke("OSC 52: Triggered confirmation prompt for user")
                } else {
                    logCallback?.invoke("OSC 52: Write request ignored (Policy: ASK, no listener attached)")
                }
            }
        }
    }

    private val _bellEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val bellEvents: SharedFlow<Unit> = _bellEvents.asSharedFlow()

    private val _attentionEvents = MutableSharedFlow<AttentionEvent>(extraBufferCapacity = 64)
    val attentionEvents: SharedFlow<AttentionEvent> = _attentionEvents.asSharedFlow()

    /**
     * Number of bells (BEL) received so far.
     *
     * Lets consumers diff bell state between snapshots (see [copy]) without collecting [bellEvents].
     */
    var bellCount: Long = 0
        internal set

    internal fun triggerBell() {
        if (config.bellBehavior == BellBehavior.IGNORE) return
        bellCount++
        _bellEvents.tryEmit(Unit)
        _attentionEvents.tryEmit(AttentionEvent.Bell())
    }

    internal fun triggerNotification(
        title: String,
        message: String,
    ) {
        _attentionEvents.tryEmit(AttentionEvent.Notification(title, message))
    }

    internal fun sendResponse(response: String) {
        onTerminalResponse?.invoke(response)
    }

    /**
     * Reports terminal focus gain or loss (`\e[I` / `\e[O`) when DEC mode 1004 ([focusReportingEnabled]) is active.
     *
     * @return The emitted escape sequence if [focusReportingEnabled] is true, or null otherwise.
     */
    fun reportFocusChanged(focused: Boolean): String? {
        if (!focusReportingEnabled) return null
        val seq = if (focused) "\u001B[I" else "\u001B[O"
        sendResponse(seq)
        return seq
    }

    /**
     * Updates the active theme polarity and emits a DSR theme notification (`\e[?997;1n` for dark,
     * `\e[?997;2n` for light) when DEC mode 2031 ([themeReportingEnabled]) is active.
     *
     * @return The emitted escape sequence if [themeReportingEnabled] is true, or null otherwise.
     */
    fun reportThemeChanged(isDark: Boolean): String? {
        isDarkTheme = isDark
        if (!themeReportingEnabled) return null
        val mode = if (isDark) 1 else 2
        val seq = "\u001B[?997;${mode}n"
        sendResponse(seq)
        return seq
    }

    /**
     * Encodes a key event using the active Kitty keyboard flags of the terminal emulator.
     */
    fun encodeKeyEvent(
        codepoint: Int,
        shiftedCodepoint: Int? = null,
        baseLayoutCodepoint: Int? = null,
        modifiers: Int = 0,
        eventType: KeyEventType = KeyEventType.PRESS,
        associatedText: String? = null,
    ): String = KittyKeyboardProtocol.encodeKeyEvent(
        codepoint = codepoint,
        shiftedCodepoint = shiftedCodepoint,
        baseLayoutCodepoint = baseLayoutCodepoint,
        modifiers = modifiers,
        eventType = eventType,
        associatedText = associatedText,
        flags = kittyKeyboardFlags,
    )

    /**
     * Updates the measured character cell dimensions in pixels for CSI 14 t / CSI 16 t window manipulation reports.
     */
    fun setCellDimensionsPx(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) {
            cellWidthPx = widthPx
            cellHeightPx = heightPx
        }
    }

    internal fun setWindowTitle(title: String) {
        _windowTitle.value = title
    }

    internal fun pushWindowTitle() {
        windowTitleStack.addLast(_windowTitle.value ?: "")
    }

    internal fun popWindowTitle() {
        val title = windowTitleStack.removeLastOrNull()
        if (title != null) {
            _windowTitle.value = if (title.isEmpty()) null else title
        }
    }

    internal fun updateWorkingDirectory(path: String?) {
        _currentWorkingDirectory.value = path
    }

    internal fun resetSemanticShellState() {
        _currentWorkingDirectory.value = null
        _lastExitCode.value = null
        _isCommandRunning.value = false
    }

    internal fun handlePromptMark(type: PromptMarkType, exitCode: Int? = null) {
        screenBuffer.recordPromptMark(type, exitCode)
        when (type) {
            PromptMarkType.PROMPT_START, PromptMarkType.COMMAND_START -> {
                _isCommandRunning.value = false
            }
            PromptMarkType.OUTPUT_START -> {
                _isCommandRunning.value = true
            }
            PromptMarkType.COMMAND_FINISHED -> {
                _isCommandRunning.value = false
                _lastExitCode.value = exitCode
            }
        }
    }

    fun getPromptMarks(): List<PromptMark> = screenBuffer.getPromptMarks()

    fun findPreviousPromptLine(
        fromAbsLine: Int = screenBuffer.scrollbackSize + screenBuffer.cursorRow,
    ): Int? = screenBuffer.findPreviousPromptLine(fromAbsLine)

    fun findNextPromptLine(
        fromAbsLine: Int = screenBuffer.scrollbackSize + screenBuffer.cursorRow,
    ): Int? = screenBuffer.findNextPromptLine(fromAbsLine)

    fun extractLastCommandOutput(): String? = screenBuffer.extractLastCommandOutput()

    /**
     * Returns a fully independent deep copy of this emulator.
     *
     * The copy carries the screen buffers (primary, alternate and scrollback), cursor and saved cursor, text
     * attributes, scroll region, all mode flags, window title and title stack, [config], [bellCount], the clipboard
     * write state and any partially parsed escape or UTF-8 sequence, so feeding the same bytes to the copy
     * and to this emulator yields the same result from this point on. Mutating one never affects the other.
     *
     * Not copied: the callbacks (pass them here, they default to none), the processing mutex, and the reactive
     * flows ([clipboardEvents], [bellEvents], [attentionEvents] start without replay). [screenState] is recomputed
     * from the copied buffer and the internal render caches start empty.
     *
     * This is not synchronised with [processOutput]; call it from the context that feeds this emulator, not
     * concurrently with it.
     */
    fun copy(
        onOsc52WriteRequested: ((String, () -> Unit) -> Unit)? = null,
        logCallback: ((String) -> Unit)? = null,
        onTerminalResponse: ((String) -> Unit)? = null,
    ): TerminalEmulator {
        // Intentionally not copied: mutex, flows, render caches (cachedScrollback*) and callbacks; see KDoc.
        val clone = TerminalEmulator(config, onOsc52WriteRequested, logCallback, onTerminalResponse)
        val bufferCopy = screenBuffer.copy()
        clone.screenBuffer = bufferCopy
        clone.ansiParser = ansiParser.copy(clone, bufferCopy, logCallback)
        clone.applicationCursorKeysEnabled = applicationCursorKeysEnabled
        clone.applicationKeypadModeEnabled = applicationKeypadModeEnabled
        clone.originModeEnabled = originModeEnabled
        clone.bracketedPasteModeEnabled = bracketedPasteModeEnabled
        clone.cursorBlinking = cursorBlinking
        clone.cursorBlinkingOverride = cursorBlinkingOverride
        clone.cursorShapeOverridden = cursorShapeOverridden
        clone.invertScreenColors = invertScreenColors
        clone.mouseTrackingMode = mouseTrackingMode
        clone.sgrMouseModeEnabled = sgrMouseModeEnabled
        clone.headlessMode = headlessMode
        clone.cellWidthPx = cellWidthPx
        clone.cellHeightPx = cellHeightPx
        clone._windowTitle.value = _windowTitle.value
        clone.windowTitleStack.addAll(windowTitleStack)
        clone._currentWorkingDirectory.value = _currentWorkingDirectory.value
        clone._lastExitCode.value = _lastExitCode.value
        clone._isCommandRunning.value = _isCommandRunning.value
        clone._progress.value = _progress.value
        clone.bellCount = bellCount
        clone.clipboardWriteCount = clipboardWriteCount
        clone.lastClipboardWrite = lastClipboardWrite
        clone.focusReportingEnabled = focusReportingEnabled
        clone.themeReportingEnabled = themeReportingEnabled
        clone.isDarkTheme = isDarkTheme
        clone.pointerShape = pointerShape
        clone.pointerShapeStack.addAll(pointerShapeStack)
        clone.cursorShape = cursorShape
        clone.dynamicForegroundRgb = dynamicForegroundRgb
        clone.dynamicBackgroundRgb = dynamicBackgroundRgb
        clone.dynamicCursorRgb = dynamicCursorRgb
        dynamicPaletteOverrides.copyInto(clone.dynamicPaletteOverrides)
        clone.synchronizedOutputEnabled = synchronizedOutputEnabled
        if (synchronizedOutputEnabled) {
            clone._screenState.value = _screenState.value
        } else {
            clone.updateScreenState()
        }
        return clone
    }

    /**
     * Parses and applies incoming terminal output bytes synchronously without acquiring [mutex].
     */
    fun processOutputSync(data: ByteArray, length: Int = data.size) {
        ansiParser.processBytes(data, length)
        updateScreenState()
    }

    /**
     * Parses and applies incoming terminal output text synchronously without acquiring [mutex].
     */
    fun processOutputSync(text: String) {
        processOutputSync(text.encodeToByteArray())
    }

    /**
     * Parses and applies incoming terminal output bytes.
     */
    suspend fun processOutput(data: ByteArray) {
        mutex.withLock {
            processOutputSync(data)
        }
    }

    /**
     * Parses and applies incoming terminal output text.
     */
    suspend fun processOutput(text: String) {
        processOutput(text.encodeToByteArray())
    }

    private fun updateScreenState(force: Boolean = false) {
        if (!force && synchronizedOutputEnabled) return
        if (headlessMode && _screenState.subscriptionCount.value == 0) return
        _screenState.value = createScreenState()
    }

    fun snapshotScreenState(): TerminalScreenState = createScreenState().also { _screenState.value = it }

    private fun createScreenState(): TerminalScreenState {
        val rows = ArrayList<Array<TerminalCell>>(screenBuffer.rows)
        var contentHeight = 0

        for (i in 0 until screenBuffer.rows) {
            val terminalRow = screenBuffer.getTerminalRow(i)

            if (!terminalRow.isEmpty()) {
                contentHeight = i + 1
            }

            val snapshot = if (terminalRow.cachedSnapshotVersion == terminalRow.version) {
                terminalRow.cachedSnapshot!!
            } else {
                val copy = terminalRow.copyOf()
                terminalRow.cachedSnapshot = copy
                terminalRow.cachedSnapshotVersion = terminalRow.version
                copy
            }
            rows.add(snapshot)
        }

        val currentScrollbackVersion = screenBuffer.scrollbackVersion
        val scrollback = if (currentScrollbackVersion == cachedScrollbackVersion) {
            cachedScrollback
        } else {
            val list = screenBuffer.getScrollback()
            cachedScrollback = list
            cachedScrollbackVersion = currentScrollbackVersion
            list
        }

        val currentGraphicsVersion = screenBuffer.graphicsVersion
        if (currentGraphicsVersion != cachedGraphicsVersion) {
            cachedImages = screenBuffer.getImages()
            cachedPlacements = screenBuffer.getPlacements()
            cachedGraphicsVersion = currentGraphicsVersion
        }
        val images = cachedImages
        val placements = cachedPlacements

        if (placements.isNotEmpty()) {
            val sbOffset = if (screenBuffer.isUsingAlternateScreen()) 0 else scrollback.size
            for (i in 0 until placements.size) {
                val p = placements[i]
                if (!p.isVirtual) {
                    val endScreenRow = p.anchorLine - sbOffset + p.rows
                    if (endScreenRow > contentHeight) {
                        contentHeight = endScreenRow.coerceAtMost(screenBuffer.rows)
                    }
                }
            }
        }

        val currentPromptMarksVersion = screenBuffer.promptMarksVersion
        val promptMarks = if (currentPromptMarksVersion == cachedPromptMarksVersion) {
            cachedPromptMarks
        } else {
            val list = screenBuffer.getPromptMarks()
            cachedPromptMarks = list
            cachedPromptMarksVersion = currentPromptMarksVersion
            list
        }

        return TerminalScreenState(
            rows = rows,
            cols = screenBuffer.cols,
            terminalRows = screenBuffer.rows,
            cursorRow = screenBuffer.cursorRow,
            cursorCol = screenBuffer.cursorCol,
            cursorVisible = screenBuffer.cursorVisible,
            scrollback = scrollback,
            contentHeight = contentHeight,
            mouseTrackingMode = mouseTrackingMode,
            sgrMouseModeEnabled = sgrMouseModeEnabled,
            bracketedPasteModeEnabled = bracketedPasteModeEnabled,
            images = images,
            imagePlacements = placements,
            synchronizedOutputEnabled = synchronizedOutputEnabled,
            focusReportingEnabled = focusReportingEnabled,
            cursorShape = cursorShape,
            currentWorkingDirectory = _currentWorkingDirectory.value,
            lastExitCode = _lastExitCode.value,
            isCommandRunning = _isCommandRunning.value,
            kittyKeyboardFlags = screenBuffer.kittyKeyboardFlags,
            dynamicForegroundRgb = dynamicForegroundRgb,
            dynamicBackgroundRgb = dynamicBackgroundRgb,
            dynamicCursorRgb = dynamicCursorRgb,
            promptMarks = promptMarks,
            cursorBlinking = cursorBlinking,
            cursorBlinkingOverride = cursorBlinkingOverride,
            cursorShapeOverridden = cursorShapeOverridden,
            dynamicPaletteOverrides = buildDynamicPaletteOverridesSnapshot(),
            graphemeClusteringEnabled = screenBuffer.graphemeClusteringEnabled,
            progress = _progress.value,
            themeReportingEnabled = themeReportingEnabled,
            pointerShape = pointerShape,
            isAltScreen = screenBuffer.alternateScreenActive,
        )
    }

    private fun buildDynamicPaletteOverridesSnapshot(): Map<Int, Int> {
        var map: LinkedHashMap<Int, Int>? = null
        for (i in dynamicPaletteOverrides.indices) {
            val rgb = dynamicPaletteOverrides[i]
            if (rgb != -1) {
                if (map == null) {
                    map = LinkedHashMap()
                }
                map[i] = rgb
            }
        }
        return map ?: emptyMap()
    }

    /**
     * Resizes the screen buffer dimensions synchronously and updates reactive screen state.
     *
     * @return true if dimensions changed, false if unchanged.
     */
    fun resizeSync(newRows: Int, newCols: Int): Boolean {
        val resized = screenBuffer.resize(newRows, newCols)
        if (resized) {
            updateScreenState()
        }
        return resized
    }

    /**
     * Resizes the screen buffer dimensions and updates reactive screen state.
     *
     * @return true if dimensions changed, false if unchanged.
     */
    suspend fun resize(
        newRows: Int,
        newCols: Int,
    ): Boolean = mutex.withLock {
        resizeSync(newRows, newCols)
    }

    /**
     * Clears all content on the active screen buffer and resets cursor position synchronously.
     */
    fun clearSync() {
        screenBuffer.clearScreen()
        screenBuffer.setCursorPosition(0, 0)
        updateScreenState()
    }

    /**
     * Clears all content on the active screen buffer and resets cursor position.
     */
    suspend fun clear() {
        mutex.withLock {
            clearSync()
        }
    }

    /**
     * Resets screen buffer, cursor, and text formatting attributes to defaults synchronously.
     */
    fun resetSync() {
        screenBuffer.clearScreen()
        screenBuffer.setCursorPosition(0, 0)
        screenBuffer.resetSavedCursor()
        screenBuffer.resetTextAttributes()
        screenBuffer.setHyperlinkUrl(null)
        screenBuffer.clearPromptMarks()
        screenBuffer.resetTabStops()
        _currentWorkingDirectory.value = null
        _lastExitCode.value = null
        _isCommandRunning.value = false
        synchronizedOutputEnabled = false
        focusReportingEnabled = false
        themeReportingEnabled = false
        _progress.value = null
        cursorShape = CursorShape.BLOCK
        cursorShapeOverridden = false
        cursorBlinking = config.cursorBlinkingDefault
        cursorBlinkingOverride = null
        screenBuffer.setGraphemeClusteringEnabled(config.graphemeClusteringDefault)
        screenBuffer.resetKittyKeyboardFlags()
        resetAllDynamicColors()
        pointerShape = null
        pointerShapeStack.clear()
        updateScreenState()
    }

    /**
     * Resets screen buffer, cursor, and text formatting attributes to defaults.
     */
    suspend fun reset() {
        mutex.withLock {
            resetSync()
        }
    }

    /**
     * Returns direct reference to underlying [ScreenBuffer] for selection and coordinate math.
     */
    fun getScreenBuffer(): ScreenBuffer = screenBuffer

    /**
     * Searches visible rows and scrollback buffer for matching text occurrences synchronously.
     */
    fun searchSync(
        query: String,
        ignoreCase: Boolean = true,
    ): List<TerminalMatch> = screenBuffer.search(query, ignoreCase)

    /**
     * Searches visible rows and scrollback buffer for matching text occurrences using [SearchOptions] synchronously.
     */
    fun searchSync(
        query: String,
        options: SearchOptions,
    ): List<TerminalMatch> = screenBuffer.search(query, options)

    /**
     * Searches visible rows and scrollback buffer for matching text occurrences.
     */
    suspend fun search(
        query: String,
        ignoreCase: Boolean = true,
    ): List<TerminalMatch> = mutex.withLock {
        searchSync(query, ignoreCase)
    }

    /**
     * Searches visible rows and scrollback buffer for matching text occurrences using [SearchOptions].
     */
    suspend fun search(
        query: String,
        options: SearchOptions,
    ): List<TerminalMatch> = mutex.withLock {
        searchSync(query, options)
    }

    /**
     * Packs visible terminal grid cells into [outBuffer] using 4 integers per cell:
     * - `offset + 0`: Unicode codepoint (`cell.char.code`)
     * - `offset + 1`: Effective foreground 24-bit RGB (`0xRRGGBB`)
     * - `offset + 2`: Effective background 24-bit RGB (`0xRRGGBB` or `-1` for transparent)
     * - `offset + 3`: Attribute bitmask:
     *   bit 0 = bold, bit 1 = italic, bit 2 = underline, bit 3 = reverse,
     *   bit 4 = dim, bit 5 = blink, bit 6 = strikethrough, bit 7 = overline,
     *   bit 8 = conceal, bit 9 = row is soft-wrapped (`isRowWrapped(row)`)
     *
     * @return Number of cells written (`0` if [outBuffer] is empty).
     */
    fun packGridToBuffer(
        outBuffer: IntArray,
        palette: TerminalPalette = TerminalPalette.DEFAULT,
        isDark: Boolean = true,
    ): Int {
        val maxCells = outBuffer.size / PACKED_CELL_INTS
        return packGridCells(maxCells, palette, isDark) { outOffset, codepoint, fgRgb, bgRgb, attrs ->
            outBuffer[outOffset] = codepoint
            outBuffer[outOffset + 1] = fgRgb
            outBuffer[outOffset + 2] = bgRgb
            outBuffer[outOffset + 3] = attrs
        }
    }

    internal inline fun packGridCells(
        maxCells: Int,
        palette: TerminalPalette,
        isDark: Boolean,
        writeCell: (outOffset: Int, codepoint: Int, fgRgb: Int, bgRgb: Int, attrs: Int) -> Unit,
    ): Int = packViewportCells(
        maxCells = maxCells,
        scrollbackOffset = 0,
        palette = palette,
        isDark = isDark,
        writeCell = writeCell,
    )

    internal inline fun packViewportCells(
        maxCells: Int,
        scrollbackOffset: Int,
        palette: TerminalPalette?,
        isDark: Boolean,
        writeCell: (outOffset: Int, codepoint: Int, fgRgb: Int, bgRgb: Int, attrs: Int) -> Unit,
    ): Int {
        if (maxCells <= 0) return 0
        val totalRows = screenBuffer.rows
        val totalCols = screenBuffer.cols
        val sbSize = if (screenBuffer.isUsingAlternateScreen()) 0 else screenBuffer.scrollbackSize
        val clampedOffset = scrollbackOffset.coerceIn(0, sbSize)
        val startLine = sbSize - clampedOffset

        var cellsWritten = 0
        var outOffset = 0
        for (r in 0 until totalRows) {
            val lineIdx = startLine + r
            val termRow = if (lineIdx < sbSize) {
                screenBuffer.getScrollbackTerminalRow(lineIdx)
            } else {
                screenBuffer.getTerminalRow(lineIdx - sbSize)
            }
            val wrappedBit = if (termRow.isWrapped) ATTR_ROW_WRAPPED else 0
            val extraClusters = termRow.extraClusters
            val rowCols = termRow.cols
            val codepoints = termRow.codepoints
            val fgRawArr = termRow.fgRaw
            val bgRawArr = termRow.bgRaw
            val rowAttrs = termRow.attrs
            for (c in 0 until totalCols) {
                if (cellsWritten >= maxCells) return cellsWritten
                val inBounds = c < rowCols
                val codepoint = if (inBounds) codepoints[c] else ' '.code
                val rawFg = if (inBounds) fgRawArr[c] else TerminalColor.RAW_COLOR_DEFAULT
                val rawBg = if (inBounds) bgRawArr[c] else TerminalColor.RAW_COLOR_DEFAULT
                val cellAttrs = if (inBounds) rowAttrs[c] else 0
                val clusterBit =
                    if (inBounds && extraClusters != null && extraClusters.containsKey(c)) {
                        ATTR_HAS_EXTRA_CLUSTER
                    } else {
                        0
                    }
                val isReverse = (cellAttrs and ATTR_REVERSE) != 0
                val fgRgb = if (palette == null) {
                    rawFg
                } else {
                    val effFg = if (isReverse) rawBg else rawFg
                    resolveDynamicRawColorRgb(
                        rawColor = effFg,
                        palette = palette,
                        isDark = isDark,
                        isBackground = isReverse,
                    )
                }
                val bgRgb = if (palette == null) {
                    rawBg
                } else {
                    val effBg = if (isReverse) rawFg else rawBg
                    resolveDynamicRawColorRgb(
                        rawColor = effBg,
                        palette = palette,
                        isDark = isDark,
                        isBackground = !isReverse,
                    )
                }
                writeCell(outOffset, codepoint, fgRgb, bgRgb, cellAttrs or wrappedBit or clusterBit)
                outOffset += PACKED_CELL_INTS
                cellsWritten++
            }
        }
        return cellsWritten
    }

    internal fun resolveDynamicRawColorRgb(
        rawColor: Int,
        palette: TerminalPalette,
        isDark: Boolean,
        isBackground: Boolean,
    ): Int = when {
        rawColor == TerminalColor.RAW_COLOR_DEFAULT -> {
            val dynamic = if (isBackground) dynamicBackgroundRgb else dynamicForegroundRgb
            dynamic ?: TerminalColor.toRgbInt(TerminalColor.Default, palette, isDark, isBackground)
        }
        (rawColor ushr 24) == 0x01 -> {
            val code = rawColor and 0xFF
            getDynamicPaletteColor(code) ?: palette.getAnsiRgb(code) ?: TerminalColor.getStandardRgb(code, isDark)
        }
        (rawColor ushr 24) == 0x02 -> {
            val code = rawColor and 0xFF
            getDynamicPaletteColor(code) ?: TerminalColor.get256Rgb(code)
        }
        else -> rawColor and 0x00FF_FFFF
    }

    /**
     * Formats pasted text with bracketed paste escape sequences if enabled in config and requested by the terminal.
     */
    fun formatPaste(text: String): String =
        if (config.bracketedPasteEnabled && bracketedPasteModeEnabled) {
            val safeText = text.replace("\u001B[201~", "").replace("\u001B[200~", "")
            "\u001B[200~$safeText\u001B[201~"
        } else {
            text
        }

    companion object {
        const val TERMINAL_VERSION: String = "1.2.2"
        const val PACKED_CELL_INTS: Int = 4
        const val ATTR_BOLD: Int = 1 shl 0
        const val ATTR_ITALIC: Int = 1 shl 1
        const val ATTR_UNDERLINE: Int = 1 shl 2
        const val ATTR_REVERSE: Int = 1 shl 3
        const val ATTR_DIM: Int = 1 shl 4
        const val ATTR_BLINK: Int = 1 shl 5
        const val ATTR_STRIKETHROUGH: Int = 1 shl 6
        const val ATTR_OVERLINE: Int = 1 shl 7
        const val ATTR_CONCEAL: Int = 1 shl 8
        const val ATTR_ROW_WRAPPED: Int = 1 shl 9
        const val ATTR_WIDE_CHAR: Int = 1 shl 10
        const val ATTR_WIDE_SPACER: Int = 1 shl 11
        const val ATTR_UNDERLINE_STYLE_SHIFT: Int = 12
        const val ATTR_UNDERLINE_STYLE_MASK: Int = 0x7 shl 12
        const val ATTR_HAS_EXTRA_CLUSTER: Int = 1 shl 15
    }
}

/**
 * Immutable snapshot of terminal screen cells, cursor, and scrollback for rendering.
 */
data class TerminalScreenState(
    val rows: List<Array<TerminalCell>>,
    val cols: Int,
    val terminalRows: Int,
    val cursorRow: Int,
    val cursorCol: Int,
    val cursorVisible: Boolean,
    val scrollback: List<Array<TerminalCell>>,
    val contentHeight: Int = 0,
    val mouseTrackingMode: MouseTrackingMode = MouseTrackingMode.None,
    val sgrMouseModeEnabled: Boolean = false,
    val bracketedPasteModeEnabled: Boolean = false,
    val images: Map<Int, TerminalImage> = emptyMap(),
    val imagePlacements: List<TerminalImagePlacement> = emptyList(),
    val synchronizedOutputEnabled: Boolean = false,
    val focusReportingEnabled: Boolean = false,
    val cursorShape: CursorShape = CursorShape.BLOCK,
    val currentWorkingDirectory: String? = null,
    val lastExitCode: Int? = null,
    val isCommandRunning: Boolean = false,
    val kittyKeyboardFlags: Int = 0,
    val dynamicForegroundRgb: Int? = null,
    val dynamicBackgroundRgb: Int? = null,
    val dynamicCursorRgb: Int? = null,
    val promptMarks: List<PromptMark> = emptyList(),
    val cursorBlinking: Boolean = false,
    val cursorBlinkingOverride: Boolean? = null,
    val cursorShapeOverridden: Boolean = false,
    val dynamicPaletteOverrides: Map<Int, Int> = emptyMap(),
    val graphemeClusteringEnabled: Boolean = true,
    val progress: TerminalProgress? = null,
    val themeReportingEnabled: Boolean = false,
    val pointerShape: TerminalPointerShape? = null,
    val isAltScreen: Boolean = false,
) {
    companion object {
        fun from(
            buffer: ScreenBuffer,
            mouseTrackingMode: MouseTrackingMode = MouseTrackingMode.None,
            sgrMouseModeEnabled: Boolean = false,
            bracketedPasteModeEnabled: Boolean = false,
            synchronizedOutputEnabled: Boolean = false,
            focusReportingEnabled: Boolean = false,
            cursorShape: CursorShape = CursorShape.BLOCK,
            currentWorkingDirectory: String? = null,
            lastExitCode: Int? = null,
            isCommandRunning: Boolean = false,
            kittyKeyboardFlags: Int = buffer.kittyKeyboardFlags,
            dynamicForegroundRgb: Int? = null,
            dynamicBackgroundRgb: Int? = null,
            dynamicCursorRgb: Int? = null,
            promptMarks: List<PromptMark> = buffer.getPromptMarks(),
            cursorBlinking: Boolean = false,
            cursorBlinkingOverride: Boolean? = null,
            cursorShapeOverridden: Boolean = false,
            dynamicPaletteOverrides: Map<Int, Int> = emptyMap(),
            graphemeClusteringEnabled: Boolean = buffer.graphemeClusteringEnabled,
            progress: TerminalProgress? = null,
            themeReportingEnabled: Boolean = false,
            pointerShape: TerminalPointerShape? = null,
        ): TerminalScreenState {
            var contentHeight = 0
            for (i in 0 until buffer.rows) {
                if (!buffer.getTerminalRow(i).isEmpty()) {
                    contentHeight = i + 1
                }
            }

            return TerminalScreenState(
                rows = buffer.getAllRows(),
                cols = buffer.cols,
                terminalRows = buffer.rows,
                cursorRow = buffer.cursorRow,
                cursorCol = buffer.cursorCol,
                cursorVisible = buffer.cursorVisible,
                scrollback = buffer.getScrollback(),
                contentHeight = contentHeight,
                mouseTrackingMode = mouseTrackingMode,
                sgrMouseModeEnabled = sgrMouseModeEnabled,
                bracketedPasteModeEnabled = bracketedPasteModeEnabled,
                images = buffer.getImages(),
                imagePlacements = buffer.getPlacements(),
                synchronizedOutputEnabled = synchronizedOutputEnabled,
                focusReportingEnabled = focusReportingEnabled,
                cursorShape = cursorShape,
                currentWorkingDirectory = currentWorkingDirectory,
                lastExitCode = lastExitCode,
                isCommandRunning = isCommandRunning,
                kittyKeyboardFlags = kittyKeyboardFlags,
                dynamicForegroundRgb = dynamicForegroundRgb,
                dynamicBackgroundRgb = dynamicBackgroundRgb,
                dynamicCursorRgb = dynamicCursorRgb,
                promptMarks = promptMarks,
                cursorBlinking = cursorBlinking,
                cursorBlinkingOverride = cursorBlinkingOverride,
                cursorShapeOverridden = cursorShapeOverridden,
                dynamicPaletteOverrides = dynamicPaletteOverrides,
                graphemeClusteringEnabled = graphemeClusteringEnabled,
                progress = progress,
                themeReportingEnabled = themeReportingEnabled,
                pointerShape = pointerShape,
                isAltScreen = buffer.alternateScreenActive,
            )
        }
    }

    /**
     * Extracts the output text of the most recent command delimited by OSC 133 `C` (output start)
     * and `D`/`A` (command finished or next prompt start), matching [ScreenBuffer.extractLastCommandOutput].
     */
    fun extractLastCommandOutput(): String? {
        val lastOutputIdx = promptMarks.indexOfLast { it.type == PromptMarkType.OUTPUT_START }
        if (lastOutputIdx < 0) return null
        val startMark = promptMarks[lastOutputIdx]
        var endMark: PromptMark? = null
        for (i in (lastOutputIdx + 1) until promptMarks.size) {
            if (promptMarks[i].type == PromptMarkType.COMMAND_FINISHED ||
                promptMarks[i].type == PromptMarkType.PROMPT_START
            ) {
                endMark = promptMarks[i]
                break
            }
        }
        val totalLines = scrollback.size + rows.size
        if (totalLines <= 0) return null
        val startLine = startMark.absLine.coerceIn(0, totalLines - 1)
        val endLine = (endMark?.absLine ?: (scrollback.size + cursorRow)).coerceIn(startLine, totalLines - 1)
        val startCol = startMark.col
        val endCol = endMark?.col ?: cursorCol

        val lines = ArrayList<String>()
        for (absIdx in startLine..endLine) {
            val rowCells = if (absIdx < scrollback.size) {
                scrollback[absIdx]
            } else {
                rows[absIdx - scrollback.size]
            }
            val fromCol = if (absIdx == startLine) startCol.coerceIn(0, rowCells.size) else 0
            val toCol = if (absIdx == endLine) endCol.coerceIn(fromCol, rowCells.size) else rowCells.size
            val sb = StringBuilder()
            for (c in fromCol until toCol) {
                val cell = rowCells[c]
                if (!cell.isWideSpacer) {
                    sb.append(cell.glyphString())
                }
            }
            lines.add(sb.toString().trimEnd())
        }
        while (lines.isNotEmpty() && lines.first().isEmpty()) {
            lines.removeAt(0)
        }
        while (lines.isNotEmpty() && lines.last().isEmpty()) {
            lines.removeAt(lines.lastIndex)
        }
        return lines.joinToString("\n")
    }

    fun getRow(index: Int): Array<TerminalCell>? = rows.getOrNull(index)

    fun getRowCount(): Int = rows.size

    fun getColCount(): Int = cols
}
