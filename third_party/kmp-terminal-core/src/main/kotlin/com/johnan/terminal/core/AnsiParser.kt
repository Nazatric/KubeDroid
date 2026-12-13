package com.johnan.terminal.core

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.min
import kotlinx.datetime.Clock

/**
 * ANSI / VT100 / xterm escape sequence parser that executes control codes and SGR attributes on [ScreenBuffer].
 */
class AnsiParser(
    private val terminalEmulator: TerminalEmulator,
    private val screenBuffer: ScreenBuffer,
    private val logCallback: ((String) -> Unit)? = null,
) {
    private enum class State {
        NORMAL,
        ESC,
        CSI,
        OSC,
        APC,
        DCS,
        PM,
        SOS,
        CHARSET,
    }

    private var state = State.NORMAL
    private var escapeInStringState: State? = null
    private val paramBuffer = StringBuilder()
    private var leftoverBytes = ByteArray(0)

    private val paramValues = IntArray(64)
    private val subParamCounts = IntArray(64)
    private val subParamValues = IntArray(64 * 8)
    private var paramCount = 0
    private var paramsParsed = false

    private var g0Charset = 'B'
    private var g1Charset = 'B'
    private var activeCharset = 0
    private var charsetTarget = 0

    private val currentCharset: Char get() = if (activeCharset == 0) g0Charset else g1Charset
    private var lastPrintableCodepoint: Int? = null
    private var pendingHighSurrogate: Char? = null

    private var kittyChunkHeader: Map<String, String>? = null
    private val kittyChunkPayload = StringBuilder()

    /**
     * Creates a copy of this parser bound to [terminalEmulator] and [screenBuffer], including any partially
     * parsed escape sequence, buffered parameters and incomplete UTF-8 bytes.
     *
     * Every mutable field is copied; the immutable constructor references are replaced by the arguments.
     */
    internal fun copy(
        terminalEmulator: TerminalEmulator,
        screenBuffer: ScreenBuffer,
        logCallback: ((String) -> Unit)? = null,
    ): AnsiParser {
        val clone = AnsiParser(terminalEmulator, screenBuffer, logCallback)
        clone.state = state
        clone.paramBuffer.append(paramBuffer)
        clone.leftoverBytes = leftoverBytes.copyOf()
        paramValues.copyInto(clone.paramValues)
        subParamCounts.copyInto(clone.subParamCounts)
        subParamValues.copyInto(clone.subParamValues)
        clone.paramCount = paramCount
        clone.paramsParsed = paramsParsed
        clone.g0Charset = g0Charset
        clone.g1Charset = g1Charset
        clone.activeCharset = activeCharset
        clone.charsetTarget = charsetTarget
        clone.lastPrintableCodepoint = lastPrintableCodepoint
        clone.pendingHighSurrogate = pendingHighSurrogate
        clone.escapeInStringState = escapeInStringState
        clone.kittyChunkHeader = kittyChunkHeader?.toMap()
        clone.kittyChunkPayload.append(kittyChunkPayload)
        return clone
    }

    companion object {
        const val MAX_OSC52_PAYLOAD_SIZE = 65536
        const val MAX_CONTROL_STRING_SIZE = 16 * 1024 * 1024
    }

    private inline fun log(
        operation: String,
        crossinline params: () -> String,
    ) {
        if (logCallback != null) {
            val now = Clock.System.now()
            val dt = now.toLocalDateTime(TimeZone.currentSystemDefault())
            val h = dt.hour.toString().padStart(2, '0')
            val m = dt.minute.toString().padStart(2, '0')
            val s = dt.second.toString().padStart(2, '0')
            val ms = (dt.nanosecond / 1_000_000).toString().padStart(3, '0')
            val timestamp = "$h:$m:$s.$ms"
            val message = "[$timestamp][terminal] $operation ${params()}"
            logCallback.invoke(message)
        }
    }

    private fun log(
        operation: String,
        params: String = "",
    ) {
        if (logCallback != null) {
            log(operation) { params }
        }
    }

    /**
     * Decodes and parses incoming UTF-8 byte stream, buffering incomplete multi-byte sequences across chunks.
     */
    fun processBytes(bytes: ByteArray, length: Int = bytes.size) {
        val len = length.coerceIn(0, bytes.size)
        if (len == 0 && leftoverBytes.isEmpty()) return

        val combinedBytes = if (leftoverBytes.isNotEmpty()) {
            val combined = ByteArray(leftoverBytes.size + len)
            leftoverBytes.copyInto(combined, 0)
            bytes.copyInto(combined, leftoverBytes.size, 0, len)
            leftoverBytes = ByteArray(0)
            combined
        } else {
            bytes
        }

        val totalLen = if (combinedBytes === bytes) len else combinedBytes.size
        var validLen = totalLen
        for (i in 1..min(3, totalLen)) {
            val byte = combinedBytes[totalLen - i].toInt()
            if ((byte and 0xC0) == 0xC0) {
                val expectedLen = when {
                    (byte and 0xE0) == 0xC0 -> 2
                    (byte and 0xF0) == 0xE0 -> 3
                    (byte and 0xF8) == 0xF0 -> 4
                    else -> 1
                }
                if (expectedLen > i) {
                    val splitPoint = totalLen - i
                    leftoverBytes = combinedBytes.copyOfRange(splitPoint, totalLen)
                    validLen = splitPoint
                }
                break
            }
        }

        if (validLen == 0) return

        val text = combinedBytes.decodeToString(startIndex = 0, endIndex = validLen)
        var charIndex = 0
        while (charIndex < text.length) {
            if (state == State.NORMAL) {
                var count = 0
                val charset = currentCharset

                while ((charIndex + count) < text.length) {
                    val c = text[charIndex + count]
                    if (isPrintable(c)) {
                        count++
                    } else {
                        break
                    }
                }

                if (count > 0 && text[charIndex + count - 1].isHighSurrogate()) {
                    count--
                }

                if (count > 0) {
                    val substring = text.substring(charIndex, charIndex + count)
                    if (charset == '0') {
                        val mapped = CharArray(substring.length)
                        for (i in substring.indices) {
                            mapped[i] = mapCharset(substring[i], charset)
                        }
                        val mappedString = mapped.concatToString()
                        screenBuffer.writeText(mappedString)
                        lastPrintableCodepoint = lastCodepoint(mappedString)
                    } else {
                        screenBuffer.writeText(substring)
                        lastPrintableCodepoint = lastCodepoint(substring)
                    }

                    charIndex += count
                    continue
                }
            }
            processChar(text[charIndex])
            charIndex++
        }
    }

    private fun lastCodepoint(text: CharSequence): Int? {
        if (text.isEmpty()) return null
        val last = text.last()
        if (last.isLowSurrogate() && text.length >= 2 && text[text.length - 2].isHighSurrogate()) {
            val high = text[text.length - 2].code
            val low = last.code
            return ((high - 0xD800) shl 10) + (low - 0xDC00) + 0x10000
        }
        return last.code
    }

    private fun mapCharset(char: Char, charset: Char): Char {
        if (charset != '0') return char
        return when (char) {
            'j' -> '┘'
            'k' -> '┐'
            'l' -> '┌'
            'm' -> '└'
            'n' -> '┼'
            'q' -> '─'
            't' -> '├'
            'u' -> '┤'
            'v' -> '┴'
            'w' -> '┬'
            'x' -> '│'
            'a' -> '▒'
            else -> char
        }
    }

    private fun isPrintable(char: Char): Boolean = (char in '\u0020'..'\u007E') || (char in '\u00A0'..'\uFFFF')

    private fun processChar(char: Char) {
        when (state) {
            State.NORMAL -> processNormal(char)
            State.ESC -> processEscape(char)
            State.CSI -> processCsi(char)
            State.OSC -> processOsc(char)
            State.APC, State.DCS, State.PM, State.SOS -> processControlString(char)
            State.CHARSET -> processCharset(char)
        }
    }

    private fun processNormal(char: Char) {
        when (char) {
            '\u001B' -> {
                pendingHighSurrogate = null
                state = State.ESC
                paramBuffer.clear()
                paramsParsed = false
            }
            '\r' -> {
                pendingHighSurrogate = null
                screenBuffer.carriageReturn()
            }
            '\n' -> {
                pendingHighSurrogate = null
                screenBuffer.lineFeed()
            }
            '\b' -> {
                pendingHighSurrogate = null
                screenBuffer.moveCursor(0, -1)
            }
            '\t' -> {
                pendingHighSurrogate = null
                screenBuffer.nextTabStop(1)
            }
            '\u000E' -> {
                pendingHighSurrogate = null
                activeCharset = 1
            }
            '\u000F' -> {
                pendingHighSurrogate = null
                activeCharset = 0
            }
            '\u0007' -> {
                pendingHighSurrogate = null
                terminalEmulator.triggerBell()
            }
            in '\u0020'..'\u007E', in '\u00A0'..'\uFFFF' -> {
                if (char.isHighSurrogate()) {
                    pendingHighSurrogate = char
                } else if (char.isLowSurrogate()) {
                    val high = pendingHighSurrogate
                    pendingHighSurrogate = null
                    if (high != null) {
                        val codepoint = ((high.code - 0xD800) shl 10) + (char.code - 0xDC00) + 0x10000
                        lastPrintableCodepoint = codepoint
                        screenBuffer.writeCodepoint(codepoint)
                    } else {
                        lastPrintableCodepoint = char.code
                        screenBuffer.writeCodepoint(char.code)
                    }
                } else {
                    pendingHighSurrogate = null
                    val mapped = mapCharset(char, currentCharset)
                    lastPrintableCodepoint = mapped.code
                    screenBuffer.writeCodepoint(mapped.code)
                }
            }
        }
    }

    private fun processEscape(char: Char) {
        if (escapeInStringState != null) {
            val prev = escapeInStringState
            escapeInStringState = null
            if (char == '\\') {
                if (prev == State.OSC) {
                    finishOsc()
                } else if (prev == State.APC) {
                    finishApc()
                } else if (prev == State.DCS) {
                    finishDcs()
                } else if (prev != null) {
                    log(prev.name) { "len=${paramBuffer.length}" }
                }
                state = State.NORMAL
                paramBuffer.clear()
                paramsParsed = false
                return
            }
            if (prev == State.OSC) {
                finishOsc()
            }
            paramBuffer.clear()
            paramsParsed = false
        }

        when (char) {
            '[' -> {
                state = State.CSI
                paramBuffer.clear()
                paramsParsed = false
            }
            ']' -> {
                state = State.OSC
                paramBuffer.clear()
                paramsParsed = false
            }
            '_' -> {
                state = State.APC
                paramBuffer.clear()
                paramsParsed = false
            }
            'P' -> {
                state = State.DCS
                paramBuffer.clear()
                paramsParsed = false
            }
            '^' -> {
                state = State.PM
                paramBuffer.clear()
                paramsParsed = false
            }
            'X' -> {
                state = State.SOS
                paramBuffer.clear()
                paramsParsed = false
            }
            '(' -> {
                state = State.CHARSET
                paramBuffer.clear()
                paramsParsed = false
                charsetTarget = 0
            }
            ')' -> {
                state = State.CHARSET
                paramBuffer.clear()
                paramsParsed = false
                charsetTarget = 1
            }
            'M' -> {
                log("RI", "Reverse Index")
                screenBuffer.cursorUp()
                state = State.NORMAL
            }
            '\\' -> {
                log("ST", "String Terminator")
                state = State.NORMAL
            }
            'D' -> {
                log("IND", "Index")
                screenBuffer.lineFeed()
                state = State.NORMAL
            }
            'E' -> {
                log("NEL", "Next Line")
                screenBuffer.carriageReturn()
                screenBuffer.lineFeed()
                state = State.NORMAL
            }
            '7' -> {
                log("DECSC", "Save Cursor")
                screenBuffer.saveCursor()
                state = State.NORMAL
            }
            '8' -> {
                log("DECRC", "Restore Cursor")
                screenBuffer.restoreCursor()
                state = State.NORMAL
            }
            'H' -> {
                log("HTS", "Horizontal Tab Set")
                screenBuffer.setTabStop()
                state = State.NORMAL
            }
            'c' -> {
                log("RIS", "Reset Initial State")
                screenBuffer.clearScreen()
                screenBuffer.setCursorPosition(0, 0)
                screenBuffer.resetSavedCursor()
                screenBuffer.resetTextAttributes()
                screenBuffer.setHyperlinkUrl(null)
                screenBuffer.clearPromptMarks()
                screenBuffer.resetTabStops()
                terminalEmulator.resetSemanticShellState()
                terminalEmulator.synchronizedOutputEnabled = false
                terminalEmulator.focusReportingEnabled = false
                terminalEmulator.cursorShape = CursorShape.BLOCK
                terminalEmulator.cursorShapeOverridden = false
                terminalEmulator.cursorBlinking = terminalEmulator.config.cursorBlinkingDefault
                terminalEmulator.cursorBlinkingOverride = null
                screenBuffer.setGraphemeClusteringEnabled(terminalEmulator.config.graphemeClusteringDefault)
                screenBuffer.resetKittyKeyboardFlags()
                terminalEmulator.resetAllDynamicColors()
                terminalEmulator.updateProgress(null)
                terminalEmulator.themeReportingEnabled = false
                state = State.NORMAL
            }
            '=' -> {
                log("DECKPAM", "Enabled")
                terminalEmulator.applicationKeypadModeEnabled = true
                state = State.NORMAL
            }
            '>' -> {
                log("DECKPNM", "Disabled (Normal)")
                terminalEmulator.applicationKeypadModeEnabled = false
                state = State.NORMAL
            }
            else -> {
                log("UNKNOWN_ESC") { "char=$char" }
                state = State.NORMAL
            }
        }
    }

    private fun processCsi(char: Char) {
        when (char) {
            in '0'..'9', ';', ':', '?', '>', '<', '=', ' ', '$', '!' -> {
                if (paramBuffer.length < 256) {
                    paramBuffer.append(char)
                }
            }
            'd' -> {
                val row = parseParam(0, 1) - 1
                log("VPA", "row=${row + 1}")
                screenBuffer.setCursorPosition(row, screenBuffer.cursorCol, terminalEmulator.originModeEnabled)
                state = State.NORMAL
            }
            'G' -> {
                val col = parseParam(0, 1) - 1
                log("CHA", "col=${col + 1}")
                screenBuffer.setCursorPosition(screenBuffer.cursorRow, col, terminalEmulator.originModeEnabled)
                state = State.NORMAL
            }
            't' -> {
                val mode = parseParam(0, 0)
                log("WindowManipulation") { "mode=$mode" }
                when (mode) {
                    14 -> terminalEmulator.sendResponse(
                        "\u001B[4;${screenBuffer.rows * terminalEmulator.cellHeightPx};" +
                            "${screenBuffer.cols * terminalEmulator.cellWidthPx}t",
                    )
                    16 -> terminalEmulator.sendResponse(
                        "\u001B[6;${terminalEmulator.cellHeightPx};${terminalEmulator.cellWidthPx}t",
                    )
                    18 -> terminalEmulator.sendResponse("\u001B[8;${screenBuffer.rows};${screenBuffer.cols}t")
                    22 -> terminalEmulator.pushWindowTitle()
                    23 -> terminalEmulator.popWindowTitle()
                }
                state = State.NORMAL
            }
            'A' -> {
                val count = parseParam(0, 1)
                log("CUU") { "count=$count" }
                screenBuffer.cursorUp(count)
                state = State.NORMAL
            }
            'B' -> {
                val count = parseParam(0, 1)
                log("CUD") { "count=$count" }
                screenBuffer.cursorDown(count)
                state = State.NORMAL
            }
            'C' -> {
                val count = parseParam(0, 1)
                log("CUF") { "count=$count" }
                screenBuffer.cursorForward(count)
                state = State.NORMAL
            }
            'D' -> {
                val count = parseParam(0, 1)
                log("CUB") { "count=$count" }
                screenBuffer.cursorBackward(count)
                state = State.NORMAL
            }
            'E' -> {
                val count = parseParam(0, 1)
                log("CNL") { "count=$count" }
                screenBuffer.cursorDown(count)
                screenBuffer.carriageReturn()
                state = State.NORMAL
            }
            'F' -> {
                val count = parseParam(0, 1)
                log("CPL") { "count=$count" }
                screenBuffer.cursorUp(count)
                screenBuffer.carriageReturn()
                state = State.NORMAL
            }
            '`' -> {
                val col = parseParam(0, 1) - 1
                log("HPA") { "col=${col + 1}" }
                screenBuffer.setCursorPosition(screenBuffer.cursorRow, col, terminalEmulator.originModeEnabled)
                state = State.NORMAL
            }
            'a' -> {
                val count = parseParam(0, 1)
                log("HPR") { "count=$count" }
                screenBuffer.cursorForward(count)
                state = State.NORMAL
            }
            'e' -> {
                val count = parseParam(0, 1)
                log("VPR") { "count=$count" }
                screenBuffer.cursorDown(count)
                state = State.NORMAL
            }
            'k' -> {
                val count = parseParam(0, 1)
                log("VPB") { "count=$count" }
                screenBuffer.cursorUp(count)
                state = State.NORMAL
            }
            'I' -> {
                val count = parseParam(0, 1)
                log("CHT") { "count=$count" }
                screenBuffer.nextTabStop(count)
                state = State.NORMAL
            }
            'Z' -> {
                val count = parseParam(0, 1)
                log("CBT") { "count=$count" }
                screenBuffer.previousTabStop(count)
                state = State.NORMAL
            }
            'g' -> {
                val mode = parseParam(0, 0)
                log("TBC") { "mode=$mode" }
                screenBuffer.clearTabStop(mode)
                state = State.NORMAL
            }
            'S' -> {
                val lines = parseParam(0, 1)
                log("SU") { "lines=$lines" }
                screenBuffer.scrollUp(lines)
                state = State.NORMAL
            }
            'T' -> {
                val lines = parseParam(0, 1)
                log("SD") { "lines=$lines" }
                screenBuffer.scrollDown(lines)
                state = State.NORMAL
            }
            'b' -> {
                val count = parseParam(0, 1)
                val cpToRepeat = lastPrintableCodepoint ?: ' '.code
                log("REP") { "codepoint=$cpToRepeat, count=$count" }
                repeat(count) { screenBuffer.writeCodepoint(cpToRepeat) }
                state = State.NORMAL
            }
            'H', 'f' -> {
                parseParamsToBuffer()
                val row = (if (paramCount > 0) paramValues[0] else 1) - 1
                val col = (if (paramCount > 1) paramValues[1] else 1) - 1
                log("CUP") { "row=${row + 1}, col=${col + 1}, originMode=${terminalEmulator.originModeEnabled}" }
                screenBuffer.setCursorPosition(row, col, terminalEmulator.originModeEnabled)
                state = State.NORMAL
            }
            'c' -> {
                val param = parseParam(0, 0)
                val prefix = if (paramBuffer.isNotEmpty()) paramBuffer[0] else ' '
                log("DA") { "prefix=$prefix, param=$param" }
                if (prefix == '>') {
                    if (param == 0) {
                        terminalEmulator.sendResponse("\u001B[>0;10;0c")
                    }
                } else if (prefix != '<' && prefix != '=' && param == 0) {
                    terminalEmulator.sendResponse("\u001B[?1;0c")
                }
                state = State.NORMAL
            }
            'n' -> {
                val param = parseParam(0, 0)
                val isPrivate = paramBuffer.isNotEmpty() && paramBuffer[0] == '?'
                log("DSR") { "isPrivate=$isPrivate, param=$param" }
                if (isPrivate) {
                    if (param == 996) {
                        val mode = if (terminalEmulator.isDarkTheme) 1 else 2
                        terminalEmulator.sendResponse("\u001B[?997;${mode}n")
                    }
                } else {
                    when (param) {
                        5 -> terminalEmulator.sendResponse("\u001B[0n")
                        6 -> {
                            val row = screenBuffer.cursorRow + 1
                            val col = screenBuffer.cursorCol + 1
                            terminalEmulator.sendResponse("\u001B[$row;${col}R")
                        }
                    }
                }
                state = State.NORMAL
            }
            'J' -> {
                val mode = parseParam(0, 0)
                log("ED") { "mode=$mode, cursor=${screenBuffer.cursorRow + 1}:${screenBuffer.cursorCol + 1}" }
                when (mode) {
                    0 -> screenBuffer.clearToEndOfScreen()
                    1 -> screenBuffer.clearToStartOfScreen()
                    2 -> screenBuffer.clearScreen()
                    3 -> screenBuffer.clearScrollback()
                }
                state = State.NORMAL
            }
            'K' -> {
                val mode = parseParam(0, 0)
                log("EL") { "mode=$mode, cursor=${screenBuffer.cursorRow + 1}:${screenBuffer.cursorCol + 1}" }
                when (mode) {
                    0 -> screenBuffer.clearToEndOfLine()
                    1 -> screenBuffer.clearToStartOfLine()
                    2 -> screenBuffer.clearLine()
                }
                state = State.NORMAL
            }
            'm' -> {
                parseParamsToBuffer()
                processSgr(paramCount)
                state = State.NORMAL
            }
            'h' -> {
                parseParamsToBuffer()
                setMode(paramCount)
                state = State.NORMAL
            }
            'l' -> {
                parseParamsToBuffer()
                resetMode(paramCount)
                state = State.NORMAL
            }
            's' -> {
                log("SCOSC", "Save Cursor")
                screenBuffer.saveCursor()
                state = State.NORMAL
            }
            'u' -> {
                when {
                    paramBuffer.isEmpty() -> {
                        log("SCORC", "Restore Cursor")
                        screenBuffer.restoreCursor()
                    }
                    paramBuffer.startsWith("?") -> {
                        log("KITTY_KBD_QUERY") { "flags=${screenBuffer.kittyKeyboardFlags}" }
                        terminalEmulator.sendResponse("\u001B[?${screenBuffer.kittyKeyboardFlags}u")
                    }
                    paramBuffer.startsWith(">") -> {
                        val flags = parseParam(0, 0)
                        log("KITTY_KBD_PUSH") { "flags=$flags" }
                        screenBuffer.pushKittyKeyboardFlags(flags)
                    }
                    paramBuffer.startsWith("<") -> {
                        val count = parseParam(0, 1)
                        log("KITTY_KBD_POP") { "count=$count" }
                        screenBuffer.popKittyKeyboardFlags(count)
                    }
                    paramBuffer.startsWith("=") -> {
                        parseParamsToBuffer()
                        val flags = if (paramCount > 0) paramValues[0] else 0
                        val mode = if (paramCount > 1 && paramValues[1] != 0) paramValues[1] else 1
                        log("KITTY_KBD_SET") { "flags=$flags, mode=$mode" }
                        screenBuffer.setKittyKeyboardFlags(flags, mode)
                    }
                }
                state = State.NORMAL
            }
            'r' -> {
                parseParamsToBuffer()
                val top = (if (paramCount > 0) paramValues[0] else 1) - 1
                val bottom = (if (paramCount > 1) paramValues[1] else screenBuffer.rows) - 1

                log("DECSTBM") { "top=${top + 1}, bottom=${bottom + 1}, bufferRows=${screenBuffer.rows}" }

                if (top >= 0 && bottom < screenBuffer.rows && top < bottom) {
                    screenBuffer.setScrollingRegion(top, bottom)
                    screenBuffer.setCursorPosition(0, 0, terminalEmulator.originModeEnabled)
                } else {
                    screenBuffer.resetScrollingRegion()
                }
                state = State.NORMAL
            }
            'L' -> {
                val count = parseParam(0, 1)
                log("IL") { "count=$count" }
                screenBuffer.insertLines(count)
                state = State.NORMAL
            }
            'M' -> {
                val count = parseParam(0, 1)
                log("DL") { "count=$count" }
                screenBuffer.deleteLines(count)
                state = State.NORMAL
            }
            'P' -> {
                val count = parseParam(0, 1)
                log("DCH") { "count=$count" }
                screenBuffer.deleteCharacters(count)
                state = State.NORMAL
            }
            '@' -> {
                val count = parseParam(0, 1)
                log("ICH") { "count=$count" }
                screenBuffer.insertCharacters(count)
                state = State.NORMAL
            }
            'X' -> {
                val count = parseParam(0, 1)
                log("ECH") { "count=$count" }
                screenBuffer.eraseCharacters(count)
                state = State.NORMAL
            }
            'q' -> {
                val param = parseParam(0, 0)
                if (paramBuffer.startsWith(">")) {
                    if (param == 0) {
                        terminalEmulator.sendResponse(
                            "\u001BP>|kmp-terminal(${TerminalEmulator.TERMINAL_VERSION})\u001B\\",
                        )
                    }
                } else if (paramBuffer.endsWith(" ")) {
                    when (param) {
                        0, 1 -> {
                            terminalEmulator.cursorShape = CursorShape.BLOCK
                            terminalEmulator.cursorBlinking = true
                        }
                        2 -> {
                            terminalEmulator.cursorShape = CursorShape.BLOCK
                            terminalEmulator.cursorBlinking = false
                        }
                        3 -> {
                            terminalEmulator.cursorShape = CursorShape.UNDERLINE
                            terminalEmulator.cursorBlinking = true
                        }
                        4 -> {
                            terminalEmulator.cursorShape = CursorShape.UNDERLINE
                            terminalEmulator.cursorBlinking = false
                        }
                        5 -> {
                            terminalEmulator.cursorShape = CursorShape.BEAM
                            terminalEmulator.cursorBlinking = true
                        }
                        6 -> {
                            terminalEmulator.cursorShape = CursorShape.BEAM
                            terminalEmulator.cursorBlinking = false
                        }
                    }
                    if (param in 0..6) {
                        terminalEmulator.cursorShapeOverridden = (param != 0)
                        terminalEmulator.cursorBlinkingOverride = when (param) {
                            0 -> null
                            1, 3, 5 -> true
                            2, 4, 6 -> false
                            else -> terminalEmulator.cursorBlinkingOverride
                        }
                    }
                }
                state = State.NORMAL
            }
            'p' -> {
                if (paramBuffer.contentEquals("!")) {
                    log("DECSTR", "Soft Terminal Reset")
                    screenBuffer.resetTextAttributes()
                    terminalEmulator.originModeEnabled = false
                    screenBuffer.setAutoWrapMode(true)
                    screenBuffer.resetScrollingRegion()
                    screenBuffer.cursorVisible = true
                    screenBuffer.resetSavedCursor()
                    screenBuffer.resetKittyKeyboardFlags()
                    screenBuffer.setHyperlinkUrl(null)
                    terminalEmulator.cursorShape = CursorShape.BLOCK
                    terminalEmulator.cursorShapeOverridden = false
                    terminalEmulator.cursorBlinking = terminalEmulator.config.cursorBlinkingDefault
                    terminalEmulator.cursorBlinkingOverride = null
                    screenBuffer.setGraphemeClusteringEnabled(terminalEmulator.config.graphemeClusteringDefault)
                    terminalEmulator.updateProgress(null)
                    terminalEmulator.themeReportingEnabled = false
                } else if (paramBuffer.startsWith("?") && paramBuffer.endsWith("$")) {
                    val mode = parseParam(0, 0)
                    log("DECRQM") { "mode=$mode" }
                    val status = when (mode) {
                        1 -> if (terminalEmulator.applicationCursorKeysEnabled) 1 else 2
                        5 -> if (terminalEmulator.invertScreenColors) 1 else 2
                        6 -> if (terminalEmulator.originModeEnabled) 1 else 2
                        7 -> if (screenBuffer.autoWrapMode) 1 else 2
                        12 -> if (terminalEmulator.cursorBlinking) 1 else 2
                        25 -> if (screenBuffer.cursorVisible) 1 else 2
                        47, 1047, 1049 -> if (screenBuffer.isUsingAlternateScreen()) 1 else 2
                        1000 -> if (terminalEmulator.mouseTrackingMode == MouseTrackingMode.Click) 1 else 2
                        1002 -> if (terminalEmulator.mouseTrackingMode == MouseTrackingMode.CellMotion) 1 else 2
                        1003 -> if (terminalEmulator.mouseTrackingMode == MouseTrackingMode.AllMotion) 1 else 2
                        1004 -> if (terminalEmulator.focusReportingEnabled) 1 else 2
                        1006 -> if (terminalEmulator.sgrMouseModeEnabled) 1 else 2
                        2004 -> if (terminalEmulator.bracketedPasteModeEnabled) 1 else 2
                        2026 -> if (terminalEmulator.synchronizedOutputEnabled) 1 else 2
                        2027 -> if (screenBuffer.graphemeClusteringEnabled) 1 else 2
                        2031 -> if (terminalEmulator.themeReportingEnabled) 1 else 2
                        else -> 0
                    }
                    terminalEmulator.sendResponse("\u001B[?$mode;${status}\$y")
                }
                state = State.NORMAL
            }
            else -> {
                log("UNKNOWN_CSI") { "char=$char, params=$paramBuffer" }
                state = State.NORMAL
            }
        }
    }

    private fun processOsc(char: Char) {
        when (char) {
            '\u0007', '\u009C' -> {
                finishOsc()
                paramBuffer.clear()
                paramsParsed = false
                state = State.NORMAL
            }
            '\u001B' -> {
                escapeInStringState = State.OSC
                state = State.ESC
            }
            else -> {
                if (paramBuffer.length < MAX_CONTROL_STRING_SIZE) {
                    paramBuffer.append(char)
                }
            }
        }
    }

    private fun finishOsc() {
        val oscData = paramBuffer.toString()
        val semicolonIndex = oscData.indexOf(';')

        if (semicolonIndex != -1) {
            val command = oscData.substring(0, semicolonIndex)
            val value = oscData.substring(semicolonIndex + 1)

            when (command) {
                "4" -> {
                    val parts = value.split(';')
                    for (i in 0 until parts.size - 1 step 2) {
                        val idx = parts[i].trim().toIntOrNull() ?: continue
                        if (idx !in 0..255) continue
                        val spec = parts[i + 1].trim()
                        if (spec == "?") {
                            val rgb = terminalEmulator.getEffectivePaletteRgb(idx)
                            terminalEmulator.sendResponse(
                                "\u001B]4;$idx;${TerminalPalette.formatOscRgbResponse(rgb)}\u001B\\",
                            )
                        } else {
                            val parsed = TerminalPalette.parseOscColorSpec(spec)
                            if (parsed != null) {
                                terminalEmulator.setDynamicPaletteColor(idx, parsed)
                            }
                        }
                    }
                }

                "10", "11", "12" -> {
                    val baseCode = command.toInt()
                    val specs = value.split(';')
                    for ((offset, rawSpec) in specs.withIndex()) {
                        val targetCode = baseCode + offset
                        if (targetCode !in 10..12) break
                        val spec = rawSpec.trim()
                        if (spec == "?") {
                            val rgb = when (targetCode) {
                                10 -> terminalEmulator.getEffectiveForegroundRgb()
                                11 -> terminalEmulator.getEffectiveBackgroundRgb()
                                else -> terminalEmulator.getEffectiveCursorRgb()
                            }
                            terminalEmulator.sendResponse(
                                "\u001B]$targetCode;${TerminalPalette.formatOscRgbResponse(rgb)}\u001B\\",
                            )
                        } else {
                            val parsed = TerminalPalette.parseOscColorSpec(spec) ?: continue
                            when (targetCode) {
                                10 -> terminalEmulator.dynamicForegroundRgb = parsed
                                11 -> terminalEmulator.dynamicBackgroundRgb = parsed
                                12 -> terminalEmulator.dynamicCursorRgb = parsed
                            }
                        }
                    }
                }

                "52" -> {
                    val parts = value.split(";")
                    if (parts.size == 2) {
                        val pd = parts[1]
                        if (pd == "?") {
                            log("OSC 52") { "Read request ignored for security" }
                        } else {
                            if (pd.length > MAX_OSC52_PAYLOAD_SIZE) {
                                log("OSC 52") {
                                    "Write payload exceeds limit ($MAX_OSC52_PAYLOAD_SIZE bytes)"
                                }
                            } else {
                                try {
                                    val decodedBytes = Base64Codec.decode(pd)
                                    val decodedString = decodedBytes.decodeToString()
                                    terminalEmulator.handleOsc52Write(decodedString)
                                } catch (e: Exception) {
                                    log("OSC 52") { "Failed to decode base64 payload: ${e.message}" }
                                }
                            }
                        }
                    } else {
                        log("OSC 52") { "Invalid payload format" }
                    }
                }

                "0", "2" -> {
                    terminalEmulator.setWindowTitle(value)
                    log("OSC", "Set window title: $value")
                }

                "7" -> {
                    val cwd = decodeOsc7WorkingDirectory(value)
                    if (cwd != null) {
                        terminalEmulator.updateWorkingDirectory(cwd)
                        log("OSC 7") { "CWD: $cwd" }
                    }
                }

                "8" -> {
                    val semi = value.indexOf(';')
                    if (semi != -1) {
                        val uri = value.substring(semi + 1).trim()
                        if (uri.isEmpty()) {
                            screenBuffer.setHyperlinkUrl(null)
                        } else if (uri.length <= 2048) {
                            screenBuffer.setHyperlinkUrl(uri)
                        }
                        log("OSC 8") { "Hyperlink: $uri" }
                    }
                }

                "9" -> {
                    if (value == "4" || value.startsWith("4;")) {
                        val payload = if (value.length > 2) value.substring(2) else ""
                        val parts = payload.split(';')
                        val stateCode = parts.getOrNull(0)?.trim()?.toIntOrNull()
                        val rawProgress =
                            parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.toIntOrNull()?.coerceIn(0, 100)
                        when (stateCode) {
                            null, 0 -> terminalEmulator.updateProgress(null)
                            1 -> terminalEmulator.updateProgress(
                                TerminalProgress(TerminalProgressState.NORMAL, rawProgress ?: 0),
                            )
                            2 -> terminalEmulator.updateProgress(
                                TerminalProgress(
                                    TerminalProgressState.ERROR,
                                    rawProgress ?: terminalEmulator.progress.value?.progress,
                                ),
                            )
                            3 -> terminalEmulator.updateProgress(
                                TerminalProgress(TerminalProgressState.INDETERMINATE, null),
                            )
                            4 -> terminalEmulator.updateProgress(
                                TerminalProgress(
                                    TerminalProgressState.PAUSED,
                                    rawProgress ?: terminalEmulator.progress.value?.progress,
                                ),
                            )
                            else -> Unit
                        }
                        log("OSC 9;4") { "Progress: $payload" }
                    } else if (value.startsWith("9;")) {
                        val rawPath = value.substring(2).trim().removeSurrounding("\"")
                        if (rawPath.isNotEmpty()) {
                            terminalEmulator.updateWorkingDirectory(rawPath)
                            log("OSC 9;9") { "CWD: $rawPath" }
                        }
                    } else {
                        terminalEmulator.triggerNotification("Terminal Notification", value)
                        log("OSC 9") { "Notification: $value" }
                    }
                }

                "133" -> {
                    val parts = value.split(';')
                    val markCode = parts.firstOrNull()?.trim()?.firstOrNull()
                    when (markCode) {
                        'A' -> terminalEmulator.handlePromptMark(PromptMarkType.PROMPT_START)
                        'B' -> terminalEmulator.handlePromptMark(PromptMarkType.COMMAND_START)
                        'C' -> terminalEmulator.handlePromptMark(PromptMarkType.OUTPUT_START)
                        'D' -> {
                            val exitCode = parts.getOrNull(1)?.trim()?.toIntOrNull()
                            terminalEmulator.handlePromptMark(PromptMarkType.COMMAND_FINISHED, exitCode)
                        }
                    }
                    log("OSC 133") { "Semantic prompt: $value" }
                }

                "777" -> {
                    val parts = value.split(";", limit = 3)
                    if (parts.isNotEmpty() && parts[0] == "notify") {
                        val title = parts.getOrElse(1) { "" }
                        val body = parts.getOrElse(2) { "" }
                        terminalEmulator.triggerNotification(title, body)
                        log("OSC 777") { "Notification: title='$title', body='$body'" }
                    }
                }

                "104" -> {
                    if (value.isBlank()) {
                        terminalEmulator.resetDynamicPaletteColor(null)
                    } else {
                        val parts = value.split(';')
                        for (part in parts) {
                            part.trim().toIntOrNull()?.let {
                                terminalEmulator.resetDynamicPaletteColor(it)
                            }
                        }
                    }
                }

                "110" -> terminalEmulator.dynamicForegroundRgb = null
                "111" -> terminalEmulator.dynamicBackgroundRgb = null
                "112" -> terminalEmulator.dynamicCursorRgb = null

                "22" -> {
                    val trimmed = value.trim()
                    when {
                        trimmed.isEmpty() || trimmed.equals("default", ignoreCase = true) -> {
                            terminalEmulator.updatePointerShape(null)
                        }
                        trimmed == "<" -> {
                            terminalEmulator.popPointerShape()
                        }
                        trimmed.startsWith(">") -> {
                            val spec = trimmed.substring(1).trim()
                            val shape = if (spec.isEmpty() || spec.equals("default", ignoreCase = true)) {
                                null
                            } else {
                                TerminalPointerShape.parse(spec)
                            }
                            terminalEmulator.pushPointerShape(shape)
                        }
                        trimmed.startsWith("?") -> {
                            val spec = trimmed.substring(1).trim()
                            val supported = spec.equals("default", ignoreCase = true) ||
                                TerminalPointerShape.parse(spec) != null
                            terminalEmulator.sendResponse("\u001B]22;${if (supported) 1 else 0}\u001B\\")
                        }
                        else -> {
                            val parsed = TerminalPointerShape.parse(trimmed)
                            if (parsed != null) {
                                terminalEmulator.updatePointerShape(parsed)
                            }
                        }
                    }
                }
            }
        } else {
            when (oscData.trim()) {
                "104" -> terminalEmulator.resetDynamicPaletteColor(null)
                "110" -> terminalEmulator.dynamicForegroundRgb = null
                "111" -> terminalEmulator.dynamicBackgroundRgb = null
                "112" -> terminalEmulator.dynamicCursorRgb = null
                "22" -> terminalEmulator.updatePointerShape(null)
            }
        }
    }

    private fun processControlString(char: Char) {
        if (char == '\u009C' || (char == '\u0007' && state == State.APC)) {
            if (state == State.APC) {
                finishApc()
            } else if (state == State.DCS && char == '\u009C') {
                finishDcs()
            }
            paramBuffer.clear()
            paramsParsed = false
            state = State.NORMAL
        } else if (char == '\u001B') {
            escapeInStringState = state
            state = State.ESC
        } else {
            if (paramBuffer.length < MAX_CONTROL_STRING_SIZE) {
                paramBuffer.append(char)
            }
        }
    }

    private fun finishApc() {
        log("APC") { "len=${paramBuffer.length}" }
        if (paramBuffer.isNotEmpty() && paramBuffer[0] == 'G' && terminalEmulator.config.kittyGraphicsEnabled) {
            processKittyApc(paramBuffer.substring(1))
        }
    }

    private fun finishDcs() {
        val dcsData = paramBuffer.toString()
        if (dcsData.startsWith("+q")) {
            val queryStr = dcsData.substring(2)
            val parts = queryStr.split(';').filter { it.isNotEmpty() }
            for (hexKey in parts) {
                val capName = decodeHexToAscii(hexKey)
                if (capName == null) {
                    terminalEmulator.sendResponse("\u001BP0+r\u001B\\")
                    continue
                }
                val capValue = when (capName) {
                    "TN", "name" -> "xterm-256color"
                    "Co", "colors" -> "256"
                    "RGB", "Tc" -> ""
                    "Smulx" -> "\u001B[4:%p1%dm"
                    "Setulc" -> "\u001B[58:2::%p1%{65536}%/%d:%p1%{256}%/%{255}%&%d:%p1%{255}%&%dm"
                    "Sync" -> "\u001B[?2026%?%p1%{1}%-%tl%eh%;"
                    "Ms" -> "\u001B]52;%p1%s;%p2%s\u0007"
                    else -> null
                }
                if (capValue == null) {
                    terminalEmulator.sendResponse("\u001BP0+r\u001B\\")
                } else if (capName == "RGB" || capName == "Tc") {
                    val encodedKey = encodeStringToHex(capName)
                    terminalEmulator.sendResponse("\u001BP1+r$encodedKey\u001B\\")
                } else {
                    val encodedKey = encodeStringToHex(capName)
                    val encodedVal = encodeStringToHex(capValue)
                    terminalEmulator.sendResponse("\u001BP1+r$encodedKey=$encodedVal\u001B\\")
                }
            }
        } else if (dcsData.startsWith("\$q")) {
            val req = dcsData.substring(2)
            when (req) {
                "m" -> terminalEmulator.sendResponse("\u001BP1\$r${screenBuffer.formatCurrentSgr()}m\u001B\\")
                "r" -> {
                    val top = screenBuffer.scrollTop + 1
                    val bottom = screenBuffer.scrollBottom + 1
                    terminalEmulator.sendResponse("\u001BP1\$r$top;${bottom}r\u001B\\")
                }
                " q" -> {
                    val ps = when (terminalEmulator.cursorShape) {
                        CursorShape.BLOCK -> if (terminalEmulator.cursorBlinking) 1 else 2
                        CursorShape.UNDERLINE -> if (terminalEmulator.cursorBlinking) 3 else 4
                        CursorShape.BEAM -> if (terminalEmulator.cursorBlinking) 5 else 6
                    }
                    terminalEmulator.sendResponse("\u001BP1\$r$ps q\u001B\\")
                }
                else -> terminalEmulator.sendResponse("\u001BP0\$r\u001B\\")
            }
        } else {
            processDcsSixel(dcsData)
        }
    }

    private fun processDcsSixel(dcsData: String) {
        if (!terminalEmulator.config.sixelGraphicsEnabled) return
        var qIdx = -1
        for (i in 0 until dcsData.length) {
            val ch = dcsData[i]
            if (ch == 'q') {
                qIdx = i
                break
            }
            if (ch !in '0'..'9' && ch != ';') {
                return
            }
        }
        if (qIdx < 0) return

        val paramStr = dcsData.substring(0, qIdx)
        val params = if (paramStr.isEmpty()) emptyList() else paramStr.split(';')
        val p2 = params.getOrNull(1)?.toIntOrNull() ?: 0
        val payload = dcsData.substring(qIdx + 1)
        val decoded = SixelDecoder.decode(
            data = payload,
            backgroundSelect = p2,
            backgroundRgb = terminalEmulator.getEffectiveBackgroundRgb(),
            maxImageMemoryBytes = terminalEmulator.config.maxImageMemoryBytes,
        ) ?: return

        val imageId = screenBuffer.allocateInternalImageId()
        val img = TerminalImage(
            id = imageId,
            widthPx = decoded.widthPx,
            heightPx = decoded.heightPx,
            rgbaBytes = decoded.rgbaBytes,
            version = screenBuffer.nextVersion(),
        )
        if (!screenBuffer.storeImage(img)) return

        val cellW = terminalEmulator.cellWidthPx.coerceAtLeast(1)
        val cellH = terminalEmulator.cellHeightPx.coerceAtLeast(1)
        val cols = ((img.widthPx + cellW - 1) / cellW).coerceAtLeast(1)
        val rows = ((img.heightPx + cellH - 1) / cellH).coerceAtLeast(1)
        val anchorLine = (if (screenBuffer.isUsingAlternateScreen()) 0 else screenBuffer.scrollbackSize) +
            screenBuffer.cursorRow

        val placement = TerminalImagePlacement(
            imageId = imageId,
            anchorLine = anchorLine,
            col = screenBuffer.cursorCol,
            cols = cols,
            rows = rows,
            isVirtual = false,
        )
        screenBuffer.addPlacement(placement)

        val lineAdvance = maxOf(rows - 1, decoded.finalCursorY / cellH)
        repeat(lineAdvance) {
            screenBuffer.lineFeed()
        }
        screenBuffer.setCursorPosition(screenBuffer.cursorRow, 0, terminalEmulator.originModeEnabled)
    }

    private fun decodeHexToAscii(hex: String): String? {
        if (hex.length % 2 != 0 || hex.isEmpty()) return null
        val sb = StringBuilder(hex.length / 2)
        for (i in 0 until hex.length step 2) {
            val b1 = hex[i]
            val b2 = hex[i + 1]
            if (b1 !in '0'..'9' && b1 !in 'a'..'f' && b1 !in 'A'..'F') return null
            if (b2 !in '0'..'9' && b2 !in 'a'..'f' && b2 !in 'A'..'F') return null
            val byteVal = hex.substring(i, i + 2).toInt(16)
            sb.append(byteVal.toChar())
        }
        return sb.toString()
    }

    private fun encodeStringToHex(str: String): String {
        val bytes = str.encodeToByteArray()
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            val hex = v.toString(16).uppercase()
            if (hex.length == 1) {
                sb.append('0')
            }
            sb.append(hex)
        }
        return sb.toString()
    }

    private fun processKittyApc(content: String) {
        val semiIdx = content.indexOf(';')
        val headerStr = if (semiIdx >= 0) content.substring(0, semiIdx) else content
        val payloadChunk = if (semiIdx >= 0) content.substring(semiIdx + 1) else ""

        val currentHeader = mutableMapOf<String, String>()
        if (headerStr.isNotEmpty()) {
            val pairs = headerStr.split(',')
            for (pair in pairs) {
                val eqIdx = pair.indexOf('=')
                if (eqIdx >= 0) {
                    val key = pair.substring(0, eqIdx).trim()
                    val value = pair.substring(eqIdx + 1).trim()
                    currentHeader[key] = value
                }
            }
        }

        val isChunked = currentHeader["m"] == "1"
        val fullHeader: Map<String, String>
        val fullPayload: String

        if (isChunked) {
            if (kittyChunkPayload.length + payloadChunk.length > MAX_CONTROL_STRING_SIZE) {
                kittyChunkHeader = null
                kittyChunkPayload.clear()
                return
            }
            val existingHeader = kittyChunkHeader?.toMutableMap() ?: mutableMapOf()
            existingHeader.putAll(currentHeader)
            kittyChunkHeader = existingHeader
            kittyChunkPayload.append(payloadChunk)
            return
        } else if (kittyChunkHeader != null) {
            if (kittyChunkPayload.length + payloadChunk.length > MAX_CONTROL_STRING_SIZE) {
                kittyChunkHeader = null
                kittyChunkPayload.clear()
                return
            }
            val existingHeader = kittyChunkHeader!!.toMutableMap()
            existingHeader.putAll(currentHeader)
            kittyChunkPayload.append(payloadChunk)
            fullHeader = existingHeader
            fullPayload = kittyChunkPayload.toString()
            kittyChunkHeader = null
            kittyChunkPayload.clear()
        } else {
            fullHeader = currentHeader
            fullPayload = payloadChunk
        }

        val action = fullHeader["a"]?.firstOrNull() ?: 'T'
        val medium = fullHeader["t"] ?: "d"
        val quiet = fullHeader["q"]?.toIntOrNull() ?: 0
        val id = fullHeader["i"]?.toIntOrNull() ?: 0
        val imageNumber = fullHeader["I"]?.toIntOrNull() ?: 0
        val placementId = fullHeader["p"]?.toIntOrNull() ?: 0

        fun sendError(message: String) {
            if (quiet < 2) {
                val keys = mutableListOf<String>()
                if (id > 0) keys.add("i=$id")
                if (imageNumber > 0) keys.add("I=$imageNumber")
                if (placementId > 0) keys.add("p=$placementId")
                val keyStr = if (keys.isNotEmpty()) keys.joinToString(",") + ";" else ";"
                terminalEmulator.sendResponse("\u001B_G$keyStr$message\u001B\\")
            }
        }

        fun sendOk() {
            if (quiet == 0 && (id > 0 || imageNumber > 0)) {
                val keys = mutableListOf<String>()
                if (id > 0) keys.add("i=$id")
                if (imageNumber > 0) keys.add("I=$imageNumber")
                if (placementId > 0) keys.add("p=$placementId")
                val keyStr = if (keys.isNotEmpty()) keys.joinToString(",") + ";" else ";"
                terminalEmulator.sendResponse("\u001B_G${keyStr}OK\u001B\\")
            }
        }

        if (medium != "d") {
            sendError("EBADF:Unsupported transmission medium")
            return
        }

        when (action) {
            'q', 't', 'T' -> {
                var targetImage: TerminalImage? = null
                if (fullPayload.isNotEmpty()) {
                    val decodedImage = decodeKittyImagePayload(fullHeader, fullPayload, ::sendError) ?: return

                    if (action == 'q') {
                        sendOk()
                        return
                    }

                    val imageId = if (id > 0) id else screenBuffer.allocateInternalImageId()
                    val version = screenBuffer.nextVersion()
                    val img = TerminalImage(
                        id = imageId,
                        imageNumber = imageNumber,
                        widthPx = decodedImage.widthPx,
                        heightPx = decodedImage.heightPx,
                        rgbaBytes = decodedImage.rgbaBytes,
                        encodedPngBytes = decodedImage.encodedPng,
                        version = version,
                    )
                    if (!screenBuffer.storeImage(img)) {
                        sendError("ENOMEM:Image exceeds maxImageMemoryBytes")
                        return
                    }
                    targetImage = img
                }

                if (action == 't') {
                    sendOk()
                    return
                }

                // If action == 'T'
                if (targetImage == null) {
                    targetImage = resolveKittyTargetImage(id, imageNumber)
                }

                if (targetImage == null) {
                    sendError("ENOENT:Image not found")
                    return
                }

                if (!placeKittyImage(targetImage, fullHeader, placementId, ::sendError)) return
                sendOk()
            }
            'p' -> {
                val targetImage = resolveKittyTargetImage(id, imageNumber)
                if (targetImage == null) {
                    sendError("ENOENT:Image not found")
                    return
                }

                if (!placeKittyImage(targetImage, fullHeader, placementId, ::sendError)) return
                sendOk()
            }
            'f' -> {
                val targetImage = resolveKittyTargetImage(id, imageNumber)
                if (targetImage == null) {
                    sendError("ENOENT:Image not found")
                    return
                }
                val rootW = targetImage.widthPx
                val rootH = targetImage.heightPx
                if (rootW <= 0 || rootH <= 0) {
                    sendError("EINVAL:Target image has invalid dimensions")
                    return
                }
                val baseFrameNum = fullHeader["c"]?.toIntOrNull() ?: 0
                val editFrameNum = fullHeader["r"]?.toIntOrNull() ?: 0
                val dstX = fullHeader["x"]?.toIntOrNull() ?: 0
                val dstY = fullHeader["y"]?.toIntOrNull() ?: 0
                val composeMode = fullHeader["X"]?.toIntOrNull() ?: 0
                val gapMs = fullHeader["z"]?.toIntOrNull()
                val bgFillRgba = fullHeader["Y"]?.toLongOrNull()

                val decodedFrame = if (fullPayload.isNotEmpty()) {
                    decodeKittyImagePayload(fullHeader, fullPayload, ::sendError) ?: return
                } else {
                    null
                }

                val canvasSize = rootW.toLong() * rootH.toLong() * 4L
                if (canvasSize > terminalEmulator.config.maxImageMemoryBytes.toLong()) {
                    sendError("ENOMEM:Animation frame exceeds maxImageMemoryBytes")
                    return
                }
                val canvas = if (baseFrameNum in 1..targetImage.totalFrameCount) {
                    targetImage.getFrameRgbaBytes(baseFrameNum - 1).copyOf()
                } else {
                    ByteArray(canvasSize.toInt()).also { buf ->
                        if (bgFillRgba != null && bgFillRgba != 0L) {
                            val r = ((bgFillRgba ushr 24) and 0xFF).toByte()
                            val g = ((bgFillRgba ushr 16) and 0xFF).toByte()
                            val b = ((bgFillRgba ushr 8) and 0xFF).toByte()
                            val a = (bgFillRgba and 0xFF).toByte()
                            var p = 0
                            while (p < buf.size) {
                                buf[p++] = r
                                buf[p++] = g
                                buf[p++] = b
                                buf[p++] = a
                            }
                        }
                    }
                }

                if (decodedFrame != null) {
                    compositeRgbaFrame(
                        dst = canvas,
                        dstW = rootW,
                        dstH = rootH,
                        src = decodedFrame.rgbaBytes,
                        srcW = decodedFrame.widthPx,
                        srcH = decodedFrame.heightPx,
                        offsetX = dstX,
                        offsetY = dstY,
                        replace = composeMode == 1,
                    )
                }

                val stored = screenBuffer.updateImageAnimation(targetImage.id) { current ->
                    val nextVersion = screenBuffer.nextVersion()
                    when {
                        editFrameNum == 1 -> {
                            current.copyWithAnimation(
                                rgbaBytes = canvas,
                                rootGapMs = gapMs ?: current.rootGapMs,
                                version = nextVersion,
                            )
                        }
                        editFrameNum in 2..current.totalFrameCount -> {
                            val updatedFrames = current.frames.toMutableList()
                            val prevFrame = updatedFrames[editFrameNum - 2]
                            updatedFrames[editFrameNum - 2] = TerminalImageFrame(
                                frameNumber = editFrameNum,
                                widthPx = rootW,
                                heightPx = rootH,
                                rgbaBytes = canvas,
                                gapMs = gapMs ?: prevFrame.gapMs,
                            )
                            current.copyWithAnimation(frames = updatedFrames, version = nextVersion)
                        }
                        else -> {
                            val updatedFrames = current.frames.toMutableList()
                            val newFrameNum = current.totalFrameCount + 1
                            updatedFrames.add(
                                TerminalImageFrame(
                                    frameNumber = newFrameNum,
                                    widthPx = rootW,
                                    heightPx = rootH,
                                    rgbaBytes = canvas,
                                    gapMs = gapMs ?: 40,
                                ),
                            )
                            current.copyWithAnimation(frames = updatedFrames, version = nextVersion)
                        }
                    }
                }
                if (!stored) {
                    sendError("ENOMEM:Animation frame exceeds maxImageMemoryBytes")
                    return
                }
                sendOk()
            }
            'a' -> {
                val targetImage = resolveKittyTargetImage(id, imageNumber)
                if (targetImage == null) {
                    sendError("ENOENT:Image not found")
                    return
                }
                val stateCode = fullHeader["s"]?.toIntOrNull()
                val loopVal = fullHeader["v"]?.toIntOrNull()
                val currentFrameParam = fullHeader["c"]?.toIntOrNull()
                val targetFrameParam = fullHeader["r"]?.toIntOrNull()
                val gapVal = fullHeader["z"]?.toIntOrNull()

                screenBuffer.updateImageAnimation(targetImage.id) { current ->
                    val nextState = when (stateCode) {
                        1 -> KittyAnimationState.STOPPED
                        2 -> KittyAnimationState.LOADING
                        3 -> KittyAnimationState.RUNNING
                        else -> current.animationState
                    }
                    val nextLoop = if (loopVal != null && loopVal > 0) loopVal else current.loopCount
                    val nextCurIdx = if (currentFrameParam != null && currentFrameParam >= 1) {
                        (currentFrameParam - 1).coerceIn(0, current.totalFrameCount - 1)
                    } else {
                        current.currentFrameIndex
                    }
                    var nextRootGap = current.rootGapMs
                    var nextFrames = current.frames
                    if (gapVal != null && targetFrameParam != null) {
                        if (targetFrameParam == 1) {
                            nextRootGap = gapVal.coerceAtLeast(0)
                        } else if (targetFrameParam in 2..current.totalFrameCount) {
                            val list = current.frames.toMutableList()
                            val existingFrame = list[targetFrameParam - 2]
                            list[targetFrameParam - 2] = TerminalImageFrame(
                                frameNumber = existingFrame.frameNumber,
                                widthPx = existingFrame.widthPx,
                                heightPx = existingFrame.heightPx,
                                rgbaBytes = existingFrame.rgbaBytes,
                                gapMs = gapVal.coerceAtLeast(0),
                            )
                            nextFrames = list
                        }
                    }
                    current.copyWithAnimation(
                        frames = nextFrames,
                        rootGapMs = nextRootGap,
                        currentFrameIndex = nextCurIdx,
                        animationState = nextState,
                        loopCount = nextLoop,
                        version = screenBuffer.nextVersion(),
                    )
                }
                sendOk()
            }
            'd' -> {
                val deleteMode = fullHeader["d"]?.firstOrNull() ?: 'a'
                val x = fullHeader["x"]?.toIntOrNull() ?: 0
                val y = fullHeader["y"]?.toIntOrNull() ?: 0
                val z = fullHeader["z"]?.toIntOrNull() ?: 0
                screenBuffer.deleteKittyGraphics(
                    mode = deleteMode,
                    id = id,
                    imageNumber = imageNumber,
                    placementId = placementId,
                    x = x,
                    y = y,
                    z = z,
                )
            }
        }
    }

    private class DecodedKittyPayload(
        val widthPx: Int,
        val heightPx: Int,
        val rgbaBytes: ByteArray,
        val encodedPng: ByteArray?,
    )

    private fun resolveKittyTargetImage(id: Int, imageNumber: Int): TerminalImage? = when {
        id > 0 -> screenBuffer.getImage(id)
        imageNumber > 0 -> screenBuffer.findLatestImageByNumber(imageNumber)
        else -> null
    }

    private fun decodeKittyImagePayload(
        fullHeader: Map<String, String>,
        fullPayload: String,
        sendError: (String) -> Unit,
    ): DecodedKittyPayload? {
        val rawBytes: ByteArray
        try {
            var decoded = Base64Codec.decode(fullPayload)
            if (fullHeader["o"] == "z") {
                decoded = ZlibInflater.inflate(decoded, terminalEmulator.config.maxImageMemoryBytes)
            }
            rawBytes = decoded
        } catch (e: Exception) {
            sendError("EINVAL:Failed to decode payload: ${e.message}")
            return null
        }

        val formatCode = fullHeader["f"]?.toIntOrNull() ?: 32
        val widthPx: Int
        val heightPx: Int
        val rgbaBytes: ByteArray
        var encodedPng: ByteArray? = null

        try {
            when (formatCode) {
                100 -> {
                    val decodedPng = PngDecoder.decode(
                        rawBytes,
                        terminalEmulator.config.maxImageMemoryBytes,
                    )
                    widthPx = decodedPng.width
                    heightPx = decodedPng.height
                    rgbaBytes = decodedPng.rgbaBytes
                    encodedPng = rawBytes
                }
                32 -> {
                    val s = fullHeader["s"]?.toIntOrNull() ?: 0
                    val v = fullHeader["v"]?.toIntOrNull() ?: 0
                    val totalPixels = s.toLong() * v.toLong()
                    val maxBytes = terminalEmulator.config.maxImageMemoryBytes.toLong()
                    require(
                        s > 0 &&
                            v > 0 &&
                            totalPixels * 4L <= maxBytes &&
                            rawBytes.size.toLong() >= totalPixels * 4L,
                    ) {
                        "Invalid RGBA payload dimensions"
                    }
                    widthPx = s
                    heightPx = v
                    rgbaBytes = if (rawBytes.size == (totalPixels * 4L).toInt()) {
                        rawBytes
                    } else {
                        rawBytes.copyOf((totalPixels * 4L).toInt())
                    }
                }
                24 -> {
                    val s = fullHeader["s"]?.toIntOrNull() ?: 0
                    val v = fullHeader["v"]?.toIntOrNull() ?: 0
                    val totalPixels = s.toLong() * v.toLong()
                    val maxBytes = terminalEmulator.config.maxImageMemoryBytes.toLong()
                    require(
                        s > 0 &&
                            v > 0 &&
                            totalPixels * 4L <= maxBytes &&
                            rawBytes.size.toLong() >= totalPixels * 3L,
                    ) {
                        "Invalid RGB payload dimensions"
                    }
                    widthPx = s
                    heightPx = v
                    val pixelCount = totalPixels.toInt()
                    val rgba = ByteArray(pixelCount * 4)
                    for (p in 0 until pixelCount) {
                        val src = p * 3
                        val dst = p * 4
                        rgba[dst] = rawBytes[src]
                        rgba[dst + 1] = rawBytes[src + 1]
                        rgba[dst + 2] = rawBytes[src + 2]
                        rgba[dst + 3] = 0xFF.toByte()
                    }
                    rgbaBytes = rgba
                }
                else -> {
                    sendError("EINVAL:Unsupported image format: $formatCode")
                    return null
                }
            }
        } catch (e: Exception) {
            sendError("EINVAL:Invalid image data: ${e.message}")
            return null
        }

        return DecodedKittyPayload(widthPx, heightPx, rgbaBytes, encodedPng)
    }

    private fun compositeRgbaFrame(
        dst: ByteArray,
        dstW: Int,
        dstH: Int,
        src: ByteArray,
        srcW: Int,
        srcH: Int,
        offsetX: Int,
        offsetY: Int,
        replace: Boolean,
    ) {
        val startX = offsetX.coerceAtLeast(0)
        val startY = offsetY.coerceAtLeast(0)
        val endX = minOf(dstW, offsetX + srcW)
        val endY = minOf(dstH, offsetY + srcH)
        if (startX >= endX || startY >= endY) return

        for (y in startY until endY) {
            val sy = y - offsetY
            for (x in startX until endX) {
                val sx = x - offsetX
                val sOff = (sy * srcW + sx) * 4
                val dOff = (y * dstW + x) * 4
                if (replace) {
                    dst[dOff] = src[sOff]
                    dst[dOff + 1] = src[sOff + 1]
                    dst[dOff + 2] = src[sOff + 2]
                    dst[dOff + 3] = src[sOff + 3]
                } else {
                    val sa = src[sOff + 3].toInt() and 0xFF
                    if (sa == 0) continue
                    if (sa == 255) {
                        dst[dOff] = src[sOff]
                        dst[dOff + 1] = src[sOff + 1]
                        dst[dOff + 2] = src[sOff + 2]
                        dst[dOff + 3] = 0xFF.toByte()
                    } else {
                        val sr = src[sOff].toInt() and 0xFF
                        val sg = src[sOff + 1].toInt() and 0xFF
                        val sb = src[sOff + 2].toInt() and 0xFF
                        val dr = dst[dOff].toInt() and 0xFF
                        val dg = dst[dOff + 1].toInt() and 0xFF
                        val db = dst[dOff + 2].toInt() and 0xFF
                        val da = dst[dOff + 3].toInt() and 0xFF
                        val invA = 255 - sa
                        val outA = sa + (da * invA + 127) / 255
                        if (outA == 0) {
                            dst[dOff] = 0
                            dst[dOff + 1] = 0
                            dst[dOff + 2] = 0
                            dst[dOff + 3] = 0
                        } else {
                            dst[dOff] = ((sr * sa + dr * da * invA / 255) / outA).coerceIn(0, 255).toByte()
                            dst[dOff + 1] = ((sg * sa + dg * da * invA / 255) / outA).coerceIn(0, 255).toByte()
                            dst[dOff + 2] = ((sb * sa + db * da * invA / 255) / outA).coerceIn(0, 255).toByte()
                            dst[dOff + 3] = outA.coerceIn(0, 255).toByte()
                        }
                    }
                }
            }
        }
    }

    private fun placeKittyImage(
        image: TerminalImage,
        header: Map<String, String>,
        placementId: Int,
        sendError: (String) -> Unit,
    ): Boolean {
        val cellW = terminalEmulator.cellWidthPx.coerceAtLeast(1)
        val cellH = terminalEmulator.cellHeightPx.coerceAtLeast(1)

        val srcX = header["x"]?.toIntOrNull() ?: 0
        val srcY = header["y"]?.toIntOrNull() ?: 0
        val srcW = header["w"]?.toIntOrNull() ?: 0
        val srcH = header["h"]?.toIntOrNull() ?: 0
        val cellOffsetX = header["X"]?.toIntOrNull() ?: 0
        val cellOffsetY = header["Y"]?.toIntOrNull() ?: 0
        val zIndex = header["z"]?.toIntOrNull() ?: 0
        val isVirtual = header["U"]?.toIntOrNull() == 1
        val cursorPolicy = header["C"]?.toIntOrNull() ?: 0

        val parentImageId = header["P"]?.toIntOrNull() ?: 0
        val parentPlacementId = header["Q"]?.toIntOrNull() ?: 0
        val relH = header["H"]?.toIntOrNull() ?: 0
        val relV = header["V"]?.toIntOrNull() ?: 0

        val effWidthPx = if (srcW > 0) srcW else image.widthPx
        val effHeightPx = if (srcH > 0) srcH else image.heightPx

        val cols = (header["c"]?.toIntOrNull() ?: ((effWidthPx + cellW - 1) / cellW)).coerceAtLeast(1)
        val rows = (header["r"]?.toIntOrNull() ?: ((effHeightPx + cellH - 1) / cellH)).coerceAtLeast(1)

        val anchorLine: Int
        val col: Int
        val isRelative = parentImageId > 0
        if (isRelative) {
            if (isVirtual) {
                sendError("EINVAL:Relative placement cannot be virtual")
                return false
            }
            val parent = screenBuffer.findPlacement(parentImageId, parentPlacementId)
            if (parent == null) {
                sendError("ENOENT:Parent placement not found")
                return false
            }
            if (screenBuffer.wouldCreatePlacementCycle(image.id, placementId, parentImageId, parentPlacementId)) {
                sendError("EINVAL:Circular relative placement")
                return false
            }
            anchorLine = parent.anchorLine + relV
            col = parent.col + relH
        } else {
            anchorLine = (if (screenBuffer.isUsingAlternateScreen()) 0 else screenBuffer.scrollbackSize) +
                screenBuffer.cursorRow
            col = screenBuffer.cursorCol
        }

        val placement = TerminalImagePlacement(
            imageId = image.id,
            placementId = placementId,
            anchorLine = anchorLine,
            col = col,
            cols = cols,
            rows = rows,
            srcX = srcX,
            srcY = srcY,
            srcWidth = srcW,
            srcHeight = srcH,
            cellOffsetX = cellOffsetX,
            cellOffsetY = cellOffsetY,
            zIndex = zIndex,
            isVirtual = isVirtual,
            parentImageId = parentImageId,
            parentPlacementId = parentPlacementId,
            relativeColOffset = if (isRelative) relH else 0,
            relativeRowOffset = if (isRelative) relV else 0,
        )
        screenBuffer.addPlacement(placement)

        if (!isVirtual && !isRelative && cursorPolicy == 0) {
            val startCol = col
            repeat(rows - 1) {
                screenBuffer.lineFeed()
            }
            screenBuffer.setCursorPosition(
                screenBuffer.cursorRow,
                (startCol + cols).coerceAtMost(screenBuffer.cols - 1),
                terminalEmulator.originModeEnabled,
            )
        }
        return true
    }

    private fun processCharset(char: Char) {
        if (charsetTarget == 0) {
            g0Charset = char
        } else {
            g1Charset = char
        }
        state = State.NORMAL
    }

    private fun parseParamsToBuffer(): Int {
        if (paramsParsed) return paramCount
        paramsParsed = true
        paramCount = 0
        subParamCounts.fill(0)
        if (paramBuffer.isEmpty()) return 0

        var start = 0
        val len = paramBuffer.length
        if (start < len) {
            val first = paramBuffer[start]
            if (first == '?' || first == '>' || first == '<' || first == '=') {
                start++
            }
        }

        var end = start
        while (end < len) {
            val c = paramBuffer[end]
            if (c == ' ' || c == '$' || c == '!') {
                break
            }
            end++
        }

        if (start >= end) {
            return 0
        }

        var paramStart = start
        var paramIdx = 0

        while (paramStart < end && paramIdx < paramValues.size) {
            var nextSemicolon = end
            for (j in paramStart until end) {
                if (paramBuffer[j] == ';') {
                    nextSemicolon = j
                    break
                }
            }

            var tokenStart = paramStart
            var isPrimary = true
            var subIdx = 0

            while (tokenStart <= nextSemicolon) {
                var nextColon = nextSemicolon
                for (j in tokenStart until nextSemicolon) {
                    if (paramBuffer[j] == ':') {
                        nextColon = j
                        break
                    }
                }

                var hasDigit = false
                var num = 0
                for (j in tokenStart until nextColon) {
                    val c = paramBuffer[j]
                    if (c in '0'..'9') {
                        num = num * 10 + (c - '0')
                        hasDigit = true
                    }
                }

                if (isPrimary) {
                    paramValues[paramIdx] = if (hasDigit) num else 0
                    isPrimary = false
                } else {
                    if (subIdx < 8) {
                        subParamValues[paramIdx * 8 + subIdx] = if (hasDigit) num else -1
                        subIdx++
                    }
                }

                if (nextColon == nextSemicolon) {
                    break
                }
                tokenStart = nextColon + 1
            }

            subParamCounts[paramIdx] = subIdx
            paramIdx++

            if (nextSemicolon == end) {
                break
            }
            paramStart = nextSemicolon + 1
            if (paramStart == end && paramIdx < paramValues.size) {
                paramValues[paramIdx] = 0
                subParamCounts[paramIdx] = 0
                paramIdx++
                break
            }
        }

        paramCount = paramIdx
        return paramCount
    }

    private fun parseParam(
        index: Int,
        default: Int,
    ): Int {
        parseParamsToBuffer()
        return if (index < paramCount) paramValues[index] else default
    }

    private fun processSgr(count: Int) {
        if (count == 0) {
            screenBuffer.resetTextAttributes()
            return
        }

        var i = 0
        while (i < count) {
            when (val code = paramValues[i]) {
                0 -> screenBuffer.resetTextAttributes()
                1 -> screenBuffer.setTextAttributes(bold = true)
                2 -> screenBuffer.setTextAttributes(dim = true)
                3 -> screenBuffer.setTextAttributes(italic = true)
                4 -> {
                    if (subParamCounts[i] > 0) {
                        val sub = subParamValues[i * 8].coerceAtLeast(0)
                        val style = UnderlineStyle.fromSubParam(sub)
                        screenBuffer.setTextAttributes(underline = style != UnderlineStyle.NONE, underlineStyle = style)
                    } else {
                        screenBuffer.setTextAttributes(underline = true, underlineStyle = UnderlineStyle.SINGLE)
                    }
                }
                5, 6 -> screenBuffer.setTextAttributes(blink = true)
                7 -> screenBuffer.setTextAttributes(reverse = true)
                8 -> screenBuffer.setTextAttributes(conceal = true)
                9 -> screenBuffer.setTextAttributes(strikethrough = true)
                21 -> screenBuffer.setTextAttributes(underline = true, underlineStyle = UnderlineStyle.DOUBLE)
                22 -> screenBuffer.setTextAttributes(bold = false, dim = false)
                23 -> screenBuffer.setTextAttributes(italic = false)
                24 -> screenBuffer.setTextAttributes(underline = false, underlineStyle = UnderlineStyle.NONE)
                25 -> screenBuffer.setTextAttributes(blink = false)
                27 -> screenBuffer.setTextAttributes(reverse = false)
                28 -> screenBuffer.setTextAttributes(conceal = false)
                29 -> screenBuffer.setTextAttributes(strikethrough = false)
                53 -> screenBuffer.setTextAttributes(overline = true)
                55 -> screenBuffer.setTextAttributes(overline = false)

                in 30..37 ->
                    screenBuffer.setTextAttributes(
                        foreground = TerminalColor.buildStandard(code - 30),
                    )
                in 90..97 ->
                    screenBuffer.setTextAttributes(
                        foreground = TerminalColor.buildStandard(code - 90 + 8),
                    )
                39 -> screenBuffer.setTextAttributes(foreground = TerminalColor.Default)

                in 40..47 ->
                    screenBuffer.setTextAttributes(
                        background = TerminalColor.buildStandard(code - 40),
                    )
                in 100..107 ->
                    screenBuffer.setTextAttributes(
                        background = TerminalColor.buildStandard(code - 100 + 8),
                    )
                49 -> screenBuffer.setTextAttributes(background = TerminalColor.Default)

                38 -> {
                    val result = parseColor(i, count)
                    if (result != null) {
                        screenBuffer.setTextAttributes(foreground = result.first)
                        i += result.second
                    }
                }
                48 -> {
                    val result = parseColor(i, count)
                    if (result != null) {
                        screenBuffer.setTextAttributes(background = result.first)
                        i += result.second
                    }
                }
                58 -> {
                    val result = parseColor(i, count)
                    if (result != null) {
                        screenBuffer.setTextAttributes(underlineColor = result.first)
                        i += result.second
                    }
                }
                59 -> screenBuffer.setTextAttributes(underlineColor = TerminalColor.Default)
            }
            i++
        }
    }

    private fun parseColor(
        i: Int,
        count: Int,
    ): Pair<TerminalColor, Int>? {
        if (subParamCounts[i] > 0) {
            if (subParamValues[i * 8] == 5 && subParamCounts[i] >= 2) {
                val colorCode = subParamValues[i * 8 + 1].coerceAtLeast(0)
                return TerminalColor.buildPalette256(colorCode) to 0
            }
            if (subParamValues[i * 8] == 2) {
                val (r, g, b) = when {
                    subParamCounts[i] >= 5 -> Triple(
                        subParamValues[i * 8 + 2],
                        subParamValues[i * 8 + 3],
                        subParamValues[i * 8 + 4],
                    )
                    subParamCounts[i] == 4 -> Triple(
                        subParamValues[i * 8 + 1],
                        subParamValues[i * 8 + 2],
                        subParamValues[i * 8 + 3],
                    )
                    else -> return null
                }
                return TerminalColor.Rgb(
                    r.coerceIn(0, 255),
                    g.coerceIn(0, 255),
                    b.coerceIn(0, 255),
                ) to 0
            }
            return null
        }
        if (i + 2 < count && paramValues[i + 1] == 5) {
            val colorCode = paramValues[i + 2]
            val color =
                if (colorCode < 16) {
                    TerminalColor.buildStandard(colorCode)
                } else {
                    TerminalColor.buildPalette256(colorCode)
                }
            return color to 2
        }
        if (i + 4 < count && paramValues[i + 1] == 2) {
            val r = paramValues[i + 2]
            val g = paramValues[i + 3]
            val b = paramValues[i + 4]
            return TerminalColor.Rgb(r, g, b) to 4
        }
        return null
    }

    private fun setMode(count: Int) {
        val isPrivate = paramBuffer.isNotEmpty() && paramBuffer[0] == '?'

        if (isPrivate) {
            for (i in 0 until count) {
                when (val mode = paramValues[i]) {
                    1 -> {
                        log("DECCKM", "Enabled")
                        terminalEmulator.applicationCursorKeysEnabled = true
                    }
                    3 -> log("DECCOLM", "132 column mode ignored")
                    4 -> log("DECSCLM", "Smooth scroll mode ignored")
                    5 -> {
                        log("DECSCNM", "Enabled (Reverse Video)")
                        terminalEmulator.invertScreenColors = true
                    }
                    6 -> {
                        log("DECOM", "Enabled (Origin Mode)")
                        terminalEmulator.originModeEnabled = true
                        screenBuffer.setCursorPosition(0, 0, true)
                    }
                    7 -> {
                        log("DECAWM", "Enabled (Auto Wrap)")
                        screenBuffer.setAutoWrapMode(true)
                    }
                    12 -> {
                        log("CursorBlinking", "Enabled")
                        terminalEmulator.cursorBlinking = true
                        terminalEmulator.cursorBlinkingOverride = true
                    }
                    25 -> {
                        log("DECTCEM", "Show Cursor")
                        screenBuffer.cursorVisible = true
                    }
                    47, 1047, 1049 -> {
                        log("Screen", "Use Alternate Buffer ($mode)")
                        screenBuffer.useAlternateScreen()
                    }
                    1000 -> {
                        if (terminalEmulator.config.mouseTrackingEnabled) {
                            log("MouseTracking", "Click (1000)")
                            terminalEmulator.mouseTrackingMode = MouseTrackingMode.Click
                        }
                    }
                    1002 -> {
                        if (terminalEmulator.config.mouseTrackingEnabled) {
                            log("MouseTracking", "CellMotion (1002)")
                            terminalEmulator.mouseTrackingMode = MouseTrackingMode.CellMotion
                        }
                    }
                    1003 -> {
                        if (terminalEmulator.config.mouseTrackingEnabled) {
                            log("MouseTracking", "AllMotion (1003)")
                            terminalEmulator.mouseTrackingMode = MouseTrackingMode.AllMotion
                        }
                    }
                    1004 -> {
                        log("FocusReporting", "Enabled (1004)")
                        terminalEmulator.focusReportingEnabled = true
                    }
                    1006 -> {
                        if (terminalEmulator.config.mouseTrackingEnabled) {
                            log("MouseTracking", "SGR Format (1006)")
                            terminalEmulator.sgrMouseModeEnabled = true
                        }
                    }
                    2004 -> {
                        log("BracketedPaste", "Enabled")
                        terminalEmulator.bracketedPasteModeEnabled = true
                    }
                    2026 -> {
                        log("SynchronizedOutput", "Enabled (2026)")
                        terminalEmulator.synchronizedOutputEnabled = true
                    }
                    2027 -> {
                        log("GraphemeClustering", "Enabled (2027)")
                        screenBuffer.setGraphemeClusteringEnabled(true)
                    }
                    2031 -> {
                        log("ThemeReporting", "Enabled (2031)")
                        terminalEmulator.themeReportingEnabled = true
                    }
                    else -> log("UNKNOWN_DEC_SET") { "mode=$mode" }
                }
            }
        } else {
            for (i in 0 until count) {
                when (val mode = paramValues[i]) {
                    4 -> log("IRM", "Insert Mode")
                    20 -> log("LNM", "Line Feed/New Line Mode")
                    else -> log("UNKNOWN_ANSI_SET") { "mode=$mode" }
                }
            }
        }
    }

    private fun resetMode(count: Int) {
        val isPrivate = paramBuffer.isNotEmpty() && paramBuffer[0] == '?'

        if (isPrivate) {
            for (i in 0 until count) {
                when (val mode = paramValues[i]) {
                    1 -> {
                        log("DECCKM", "Disabled")
                        terminalEmulator.applicationCursorKeysEnabled = false
                    }
                    3 -> log("DECCOLM", "80 column mode ignored")
                    4 -> log("DECSCLM", "Jump scroll mode ignored")
                    5 -> {
                        log("DECSCNM", "Disabled (Normal Video)")
                        terminalEmulator.invertScreenColors = false
                    }
                    6 -> {
                        log("DECOM", "Disabled (Absolute Origin)")
                        terminalEmulator.originModeEnabled = false
                        screenBuffer.setCursorPosition(0, 0, false)
                    }
                    7 -> {
                        log("DECAWM", "Disabled (No Auto Wrap)")
                        screenBuffer.setAutoWrapMode(false)
                    }
                    12 -> {
                        log("CursorBlinking", "Disabled")
                        terminalEmulator.cursorBlinking = false
                        terminalEmulator.cursorBlinkingOverride = false
                    }
                    25 -> {
                        log("DECTCEM", "Hide Cursor")
                        screenBuffer.cursorVisible = false
                    }
                    47, 1047, 1049 -> {
                        log("Screen", "Use Primary Buffer ($mode)")
                        screenBuffer.usePrimaryScreen()
                    }
                    1000, 1002, 1003 -> {
                        log("MouseTracking", "Disabled")
                        terminalEmulator.mouseTrackingMode = MouseTrackingMode.None
                    }
                    1004 -> {
                        log("FocusReporting", "Disabled (1004)")
                        terminalEmulator.focusReportingEnabled = false
                    }
                    1006 -> {
                        log("MouseTracking", "SGR Format Disabled (1006)")
                        terminalEmulator.sgrMouseModeEnabled = false
                    }
                    2004 -> {
                        log("BracketedPaste", "Disabled")
                        terminalEmulator.bracketedPasteModeEnabled = false
                    }
                    2026 -> {
                        log("SynchronizedOutput", "Disabled (2026)")
                        terminalEmulator.synchronizedOutputEnabled = false
                    }
                    2027 -> {
                        log("GraphemeClustering", "Disabled (2027)")
                        screenBuffer.setGraphemeClusteringEnabled(false)
                    }
                    2031 -> {
                        log("ThemeReporting", "Disabled (2031)")
                        terminalEmulator.themeReportingEnabled = false
                    }
                    else -> log("UNKNOWN_DEC_RESET") { "mode=$mode" }
                }
            }
        } else {
            for (i in 0 until count) {
                when (val mode = paramValues[i]) {
                    4 -> log("IRM", "Replace Mode")
                    20 -> log("LNM", "Normal Line Feed")
                    else -> log("UNKNOWN_ANSI_RESET") { "mode=$mode" }
                }
            }
        }
    }
}
