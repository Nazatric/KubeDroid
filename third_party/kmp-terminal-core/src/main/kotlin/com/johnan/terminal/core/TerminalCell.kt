package com.johnan.terminal.core

/**
 * Character cell within the terminal grid containing glyph data and visual styling attributes.
 */
data class TerminalCell(
    val char: Char = ' ',
    val foregroundColor: TerminalColor = TerminalColor.Default,
    val backgroundColor: TerminalColor = TerminalColor.Default,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val reverse: Boolean = false,
    val dim: Boolean = false,
    val blink: Boolean = false,
    val strikethrough: Boolean = false,
    val overline: Boolean = false,
    val conceal: Boolean = false,
    val codepoint: Int = char.code,
    val width: Int = 1,
    val isWideSpacer: Boolean = false,
    val underlineColor: TerminalColor = TerminalColor.Default,
    val kittyPlaceholderInfo: Int = 0,
    val underlineStyle: UnderlineStyle = if (underline) UnderlineStyle.SINGLE else UnderlineStyle.NONE,
    val hyperlinkUrl: String? = null,
    val extraCluster: String? = null,
) {
    /**
     * Resolves foreground color taking reverse video (inverse attribute) into account.
     */
    fun getEffectiveForegroundColor(): TerminalColor = if (reverse) backgroundColor else foregroundColor

    /**
     * Resolves background color taking reverse video (inverse attribute) into account.
     */
    fun getEffectiveBackgroundColor(): TerminalColor = if (reverse) foregroundColor else backgroundColor

    /**
     * Helper string representation of this cell's glyph, handling surrogate pairs and spacers.
     */
    fun glyphString(): String {
        if (isWideSpacer) return ""
        if (extraCluster == null) {
            if (codepoint <= 0xFFFF) return codepoint.toChar().toString()
            val high = ((codepoint - 0x10000) shr 10) + 0xD800
            val low = ((codepoint - 0x10000) and 0x3FF) + 0xDC00
            return charArrayOf(high.toChar(), low.toChar()).concatToString()
        }
        val sb = StringBuilder(2 + extraCluster.length)
        UnicodeWidth.appendCodepoint(sb, codepoint)
        sb.append(extraCluster)
        return sb.toString()
    }

    /**
     * Returns true if the cell has default attributes and blank character content.
     */
    fun isDefault(): Boolean {
        if (this === EMPTY) return true
        if (char.code == 32 && this === ASCII_CACHE[32]) return true

        return char == ' ' &&
            codepoint == 32 &&
            width == 1 &&
            !isWideSpacer &&
            foregroundColor === TerminalColor.Default &&
            backgroundColor === TerminalColor.Default &&
            underlineColor === TerminalColor.Default &&
            kittyPlaceholderInfo == 0 &&
            !bold &&
            !italic &&
            !underline &&
            underlineStyle == UnderlineStyle.NONE &&
            !reverse &&
            !dim &&
            !blink &&
            !strikethrough &&
            !overline &&
            !conceal &&
            hyperlinkUrl == null &&
            extraCluster == null
    }

    companion object {
        val EMPTY = TerminalCell()

        private val ASCII_CACHE = Array(128) { i ->
            TerminalCell(char = i.toChar())
        }

        internal fun getCachedAscii(code: Int): TerminalCell = ASCII_CACHE[code]

        /**
         * Creates a [TerminalCell] for a 32-bit Unicode [codepoint] with visual attributes.
         */
        fun createCodepoint(
            codepoint: Int,
            foregroundColor: TerminalColor = TerminalColor.Default,
            backgroundColor: TerminalColor = TerminalColor.Default,
            bold: Boolean = false,
            italic: Boolean = false,
            underline: Boolean = false,
            reverse: Boolean = false,
            dim: Boolean = false,
            blink: Boolean = false,
            strikethrough: Boolean = false,
            overline: Boolean = false,
            conceal: Boolean = false,
            width: Int = UnicodeWidth.wcwidth(codepoint).coerceAtLeast(1),
            isWideSpacer: Boolean = false,
            underlineColor: TerminalColor = TerminalColor.Default,
            kittyPlaceholderInfo: Int = 0,
            underlineStyle: UnderlineStyle = if (underline) UnderlineStyle.SINGLE else UnderlineStyle.NONE,
            hyperlinkUrl: String? = null,
            extraCluster: String? = null,
        ): TerminalCell {
            if (codepoint in 0..127 &&
                !isWideSpacer &&
                width == 1 &&
                foregroundColor === TerminalColor.Default &&
                backgroundColor === TerminalColor.Default &&
                underlineColor === TerminalColor.Default &&
                kittyPlaceholderInfo == 0 &&
                !bold &&
                !italic &&
                !underline &&
                underlineStyle == UnderlineStyle.NONE &&
                !reverse &&
                !dim &&
                !blink &&
                !strikethrough &&
                !overline &&
                !conceal &&
                hyperlinkUrl == null &&
                extraCluster == null
            ) {
                return ASCII_CACHE[codepoint]
            }

            val ch = if (codepoint in 0..0xFFFF) codepoint.toChar() else ' '
            return TerminalCell(
                char = ch,
                foregroundColor = foregroundColor,
                backgroundColor = backgroundColor,
                bold = bold,
                italic = italic,
                underline = underline || underlineStyle != UnderlineStyle.NONE,
                reverse = reverse,
                dim = dim,
                blink = blink,
                strikethrough = strikethrough,
                overline = overline,
                conceal = conceal,
                codepoint = codepoint,
                width = width,
                isWideSpacer = isWideSpacer,
                underlineColor = underlineColor,
                kittyPlaceholderInfo = kittyPlaceholderInfo,
                underlineStyle = underlineStyle,
                hyperlinkUrl = hyperlinkUrl,
                extraCluster = extraCluster,
            )
        }

        /**
         * Obtains a cell instance, leveraging flyweight cached ASCII instances for plain text.
         */
        fun create(
            char: Char,
            foregroundColor: TerminalColor = TerminalColor.Default,
            backgroundColor: TerminalColor = TerminalColor.Default,
            bold: Boolean = false,
            italic: Boolean = false,
            underline: Boolean = false,
            reverse: Boolean = false,
            dim: Boolean = false,
            blink: Boolean = false,
            strikethrough: Boolean = false,
            overline: Boolean = false,
            conceal: Boolean = false,
            underlineColor: TerminalColor = TerminalColor.Default,
            kittyPlaceholderInfo: Int = 0,
            underlineStyle: UnderlineStyle = if (underline) UnderlineStyle.SINGLE else UnderlineStyle.NONE,
            hyperlinkUrl: String? = null,
        ): TerminalCell = createCodepoint(
            codepoint = char.code,
            foregroundColor = foregroundColor,
            backgroundColor = backgroundColor,
            bold = bold,
            italic = italic,
            underline = underline,
            reverse = reverse,
            dim = dim,
            blink = blink,
            strikethrough = strikethrough,
            overline = overline,
            conceal = conceal,
            underlineColor = underlineColor,
            kittyPlaceholderInfo = kittyPlaceholderInfo,
            underlineStyle = underlineStyle,
            hyperlinkUrl = hyperlinkUrl,
        )
    }
}

/**
 * Terminal color representation supporting standard ANSI, 256-color palette, and 24-bit TrueColor RGB.
 */
sealed class TerminalColor {
    data object Default : TerminalColor()

    data class Standard(
        val code: Int
    ) : TerminalColor()

    data class Palette256(
        val code: Int
    ) : TerminalColor()

    data class Rgb(
        val r: Int,
        val g: Int,
        val b: Int
    ) : TerminalColor()

    companion object {
        const val TRANSPARENT_RGB: Int = -1

        private val STANDARD_DARK_CACHE = IntArray(16) { i -> computeStandardRgb(i, true) }
        private val STANDARD_LIGHT_CACHE = IntArray(16) { i -> computeStandardRgb(i, false) }
        private val PALETTE_256_CACHE = IntArray(256) { i -> compute256Rgb(i) }

        private val STANDARD_INSTANCES = Array(16) { i -> Standard(i) }
        private val PALETTE_256_INSTANCES = Array(256) { i -> Palette256(i) }

        /**
         * Returns flyweight cached [Standard] color instance for codes 0..15.
         */
        fun buildStandard(code: Int): Standard = if (code in 0..15) STANDARD_INSTANCES[code] else Standard(code)

        /**
         * Returns flyweight cached [Palette256] color instance for codes 0..255.
         */
        fun buildPalette256(
            code: Int
        ): Palette256 = if (code in 0..255) PALETTE_256_INSTANCES[code] else Palette256(code)

        /**
         * Converts this [TerminalColor] to a 24-bit RGB integer (0xRRGGBB).
         * Returns [TRANSPARENT_RGB] (-1) when [terminalColor] is [Default] as a background and [palette] is null.
         */
        fun toRgbInt(
            terminalColor: TerminalColor,
            palette: TerminalPalette? = null,
            isDark: Boolean = true,
            isBackground: Boolean = false,
        ): Int = when (terminalColor) {
            is Default -> {
                if (isBackground) {
                    palette?.background ?: TRANSPARENT_RGB
                } else {
                    palette?.foreground ?: (if (isDark) 0xE0E0E0 else 0x000000)
                }
            }
            is Standard -> {
                palette?.getAnsiRgb(terminalColor.code) ?: getStandardRgb(terminalColor.code, isDark)
            }
            is Palette256 -> get256Rgb(terminalColor.code)
            is Rgb -> ((terminalColor.r and 0xFF) shl 16) or ((terminalColor.g and 0xFF) shl 8) or
                (terminalColor.b and 0xFF)
        }

        const val RAW_COLOR_DEFAULT: Int = -1

        fun toRawColorInt(terminalColor: TerminalColor): Int = when (terminalColor) {
            is Default -> RAW_COLOR_DEFAULT
            is Standard -> 0x0100_0000 or (terminalColor.code and 0xFF)
            is Palette256 -> 0x0200_0000 or (terminalColor.code and 0xFF)
            is Rgb -> ((terminalColor.r and 0xFF) shl 16) or ((terminalColor.g and 0xFF) shl 8) or
                (terminalColor.b and 0xFF)
        }

        fun fromRawColorInt(raw: Int): TerminalColor = when {
            raw == RAW_COLOR_DEFAULT -> Default
            (raw ushr 24) == 0x01 -> buildStandard(raw and 0xFF)
            (raw ushr 24) == 0x02 -> buildPalette256(raw and 0xFF)
            else -> Rgb((raw ushr 16) and 0xFF, (raw ushr 8) and 0xFF, raw and 0xFF)
        }

        fun red(rgb: Int): Int = (rgb shr 16) and 0xFF

        fun green(rgb: Int): Int = (rgb shr 8) and 0xFF

        fun blue(rgb: Int): Int = rgb and 0xFF

        internal fun getStandardRgb(code: Int, isDark: Boolean): Int = if (code in 0..15) {
            if (isDark) STANDARD_DARK_CACHE[code] else STANDARD_LIGHT_CACHE[code]
        } else {
            if (isDark) 0xE0E0E0 else 0x000000
        }

        private fun computeStandardRgb(code: Int, isDark: Boolean): Int = when (code) {
            0 -> 0x000000
            1 -> 0xCD0000
            2 -> 0x00CD00
            3 -> 0xCDCD00
            4 -> 0x0000EE
            5 -> 0xCD00CD
            6 -> 0x00CDCD
            7 -> 0xE5E5E5
            8 -> 0x7F7F7F
            9 -> 0xFF0000
            10 -> 0x00FF00
            11 -> 0xFFFF00
            12 -> 0x5C5CFF
            13 -> 0xFF00FF
            14 -> 0x00FFFF
            15 -> 0xFFFFFF
            else -> if (isDark) 0xE0E0E0 else 0x000000
        }

        internal fun get256Rgb(code: Int): Int = if (code in 0..255) PALETTE_256_CACHE[code] else 0xE0E0E0

        private fun compute256Rgb(code: Int): Int = when {
            code < 16 -> computeStandardRgb(code, true)
            code < 232 -> {
                val index = code - 16
                val r = (index / 36) * 51
                val g = ((index % 36) / 6) * 51
                val b = (index % 6) * 51
                (r shl 16) or (g shl 8) or b
            }
            code < 256 -> {
                val gray = 8 + (code - 232) * 10
                (gray shl 16) or (gray shl 8) or gray
            }
            else -> 0xE0E0E0
        }
    }
}
