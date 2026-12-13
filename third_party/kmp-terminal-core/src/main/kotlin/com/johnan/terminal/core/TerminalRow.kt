package com.johnan.terminal.core

/**
 * Optimized row wrapper tracking version and non-default cell count over compact Struct-of-Arrays (SoA)
 * primitive buffers with lazy sparse side-tables for uncommon cell metadata.
 */
internal class TerminalRow(
    val cols: Int
) {
    internal val codepoints: IntArray = IntArray(cols) { ' '.code }
    internal val fgRaw: IntArray = IntArray(cols) { TerminalColor.RAW_COLOR_DEFAULT }
    internal val bgRaw: IntArray = IntArray(cols) { TerminalColor.RAW_COLOR_DEFAULT }
    internal val attrs: IntArray = IntArray(cols)

    internal var underlineColors: MutableMap<Int, Int>? = null
    internal var kittyPlaceholderInfos: MutableMap<Int, Int>? = null
    internal var hyperlinks: MutableMap<Int, String>? = null
    internal var extraClusters: MutableMap<Int, String>? = null

    var version: Long = 0
        private set

    var nonDefaultCells: Int = 0
        private set

    var isWrapped: Boolean = false
    var wrappedForWideChar: Boolean = false

    var cachedSnapshot: Array<TerminalCell>? = null
    var cachedSnapshotVersion: Long = -1

    fun isEmpty(): Boolean = nonDefaultCells == 0

    internal fun isCellDefault(index: Int): Boolean {
        if (codepoints[index] != ' '.code) return false
        if (fgRaw[index] != TerminalColor.RAW_COLOR_DEFAULT) return false
        if (bgRaw[index] != TerminalColor.RAW_COLOR_DEFAULT) return false
        if (attrs[index] != 0) return false
        if (underlineColors?.containsKey(index) == true) return false
        if (kittyPlaceholderInfos?.containsKey(index) == true) return false
        if (hyperlinks?.containsKey(index) == true) return false
        if (extraClusters?.containsKey(index) == true) return false
        return true
    }

    internal fun isWideSpacerAt(index: Int): Boolean = (attrs[index] and ATTR_WIDE_SPACER) != 0

    internal fun widthAt(index: Int): Int {
        val a = attrs[index]
        return when {
            (a and ATTR_WIDE_SPACER) != 0 -> 0
            (a and ATTR_WIDE_CHAR) != 0 -> 2
            else -> 1
        }
    }

    internal fun getKittyPlaceholderInfo(index: Int): Int = kittyPlaceholderInfos?.get(index) ?: 0

    internal fun setKittyPlaceholderInfo(index: Int, info: Int): Boolean {
        val prevInfo = kittyPlaceholderInfos?.get(index) ?: 0
        if (prevInfo == info) return false
        val oldIsDefault = isCellDefault(index)
        if (info == 0) {
            kittyPlaceholderInfos?.let { map ->
                map.remove(index)
                if (map.isEmpty()) kittyPlaceholderInfos = null
            }
        } else {
            val map = kittyPlaceholderInfos ?: HashMap<Int, Int>(4).also { kittyPlaceholderInfos = it }
            map[index] = info
        }
        val newIsDefault = isCellDefault(index)
        if (oldIsDefault != newIsDefault) {
            if (newIsDefault) nonDefaultCells-- else nonDefaultCells++
        }
        return true
    }

    internal fun getExtraCluster(index: Int): String? = extraClusters?.get(index)

    internal fun setExtraCluster(index: Int, extra: String?): Boolean {
        val normalized = extra?.takeIf { it.isNotEmpty() }
        val prev = extraClusters?.get(index)
        if (prev == normalized) return false
        val oldIsDefault = isCellDefault(index)
        if (normalized == null) {
            extraClusters?.let { map ->
                map.remove(index)
                if (map.isEmpty()) extraClusters = null
            }
        } else {
            val map = extraClusters ?: HashMap<Int, String>(4).also { extraClusters = it }
            map[index] = normalized
        }
        val newIsDefault = isCellDefault(index)
        if (oldIsDefault != newIsDefault) {
            if (newIsDefault) nonDefaultCells-- else nonDefaultCells++
        }
        return true
    }

    internal fun appendExtraCodepoint(index: Int, codepoint: Int): Boolean {
        val existing = extraClusters?.get(index) ?: ""
        val needed = if (codepoint <= 0xFFFF) 1 else 2
        if (existing.length + needed > UnicodeWidth.MAX_EXTRA_CLUSTER_CHARS) {
            return false
        }
        val sb = StringBuilder(existing.length + needed)
        sb.append(existing)
        UnicodeWidth.appendCodepoint(sb, codepoint)
        val oldIsDefault = isCellDefault(index)
        val map = extraClusters ?: HashMap<Int, String>(4).also { extraClusters = it }
        map[index] = sb.toString()
        val newIsDefault = isCellDefault(index)
        if (oldIsDefault != newIsDefault) {
            if (newIsDefault) nonDefaultCells-- else nonDefaultCells++
        }
        return true
    }

    internal fun setWidthFlag(index: Int, wide: Boolean): Boolean {
        val oldAttrs = attrs[index]
        val newAttrs = if (wide) {
            (oldAttrs and ATTR_WIDE_SPACER.inv()) or ATTR_WIDE_CHAR
        } else {
            oldAttrs and ATTR_WIDE_CHAR.inv()
        }
        if (oldAttrs == newAttrs) return false
        val oldIsDefault = isCellDefault(index)
        attrs[index] = newAttrs
        val newIsDefault = isCellDefault(index)
        if (oldIsDefault != newIsDefault) {
            if (newIsDefault) nonDefaultCells-- else nonDefaultCells++
        }
        return true
    }

    internal fun appendGlyphTo(index: Int, sb: StringBuilder) {
        if (isWideSpacerAt(index)) return
        UnicodeWidth.appendCodepoint(sb, codepoints[index])
        extraClusters?.get(index)?.let { sb.append(it) }
    }

    operator fun get(index: Int): TerminalCell {
        val cp = codepoints[index]
        val fg = fgRaw[index]
        val bg = bgRaw[index]
        val a = attrs[index]
        val uc = underlineColors?.get(index) ?: TerminalColor.RAW_COLOR_DEFAULT
        val kitty = kittyPlaceholderInfos?.get(index) ?: 0
        val hl = hyperlinks?.get(index)
        val extra = extraClusters?.get(index)

        if (a == 0 &&
            fg == TerminalColor.RAW_COLOR_DEFAULT &&
            bg == TerminalColor.RAW_COLOR_DEFAULT &&
            uc == TerminalColor.RAW_COLOR_DEFAULT &&
            kitty == 0 &&
            hl == null &&
            extra == null
        ) {
            if (cp == ' '.code) return TerminalCell.EMPTY
            if (cp in 0..127) return TerminalCell.getCachedAscii(cp)
        }

        val ch = if (cp in 0..0xFFFF) cp.toChar() else ' '
        val isSpacer = (a and ATTR_WIDE_SPACER) != 0
        val isWide = (a and ATTR_WIDE_CHAR) != 0
        val styleOrd = (a and ATTR_UNDERLINE_STYLE_MASK) ushr ATTR_UNDERLINE_STYLE_SHIFT
        val uStyle = UNDERLINE_STYLES.getOrElse(styleOrd) { UnderlineStyle.NONE }
        val underline = (a and ATTR_UNDERLINE) != 0 || uStyle != UnderlineStyle.NONE

        return TerminalCell(
            char = ch,
            foregroundColor = TerminalColor.fromRawColorInt(fg),
            backgroundColor = TerminalColor.fromRawColorInt(bg),
            bold = (a and ATTR_BOLD) != 0,
            italic = (a and ATTR_ITALIC) != 0,
            underline = underline,
            reverse = (a and ATTR_REVERSE) != 0,
            dim = (a and ATTR_DIM) != 0,
            blink = (a and ATTR_BLINK) != 0,
            strikethrough = (a and ATTR_STRIKETHROUGH) != 0,
            overline = (a and ATTR_OVERLINE) != 0,
            conceal = (a and ATTR_CONCEAL) != 0,
            codepoint = cp,
            width = when {
                isSpacer -> 0
                isWide -> 2
                else -> 1
            },
            isWideSpacer = isSpacer,
            underlineColor = TerminalColor.fromRawColorInt(uc),
            kittyPlaceholderInfo = kitty,
            underlineStyle = uStyle,
            hyperlinkUrl = hl,
            extraCluster = extra,
        )
    }

    operator fun set(
        index: Int,
        value: TerminalCell,
    ) {
        if (setCell(index, value)) {
            version++
        }
    }

    /**
     * Resets a contiguous range of cells to default blank state without allocating cell objects.
     *
     * @return true if any cell values changed.
     */
    internal fun clearCells(
        startIndex: Int,
        endIndex: Int,
    ): Boolean {
        if (startIndex == 0 && endIndex >= cols) {
            isWrapped = false
            wrappedForWideChar = false
        }
        if (nonDefaultCells == 0) return false

        var changed = false
        for (i in startIndex until endIndex) {
            if (!isCellDefault(i)) {
                codepoints[i] = ' '.code
                fgRaw[i] = TerminalColor.RAW_COLOR_DEFAULT
                bgRaw[i] = TerminalColor.RAW_COLOR_DEFAULT
                attrs[i] = 0
                underlineColors?.remove(i)
                kittyPlaceholderInfos?.remove(i)
                hyperlinks?.remove(i)
                extraClusters?.remove(i)
                nonDefaultCells--
                changed = true
            }
        }
        pruneEmptySideTables()
        return changed
    }

    /**
     * Updates a cell directly from primitive values without allocating a [TerminalCell] or bumping [version].
     *
     * @return true if any field at [index] changed.
     */
    internal fun setPrimitiveCell(
        index: Int,
        codepoint: Int,
        fgRawColor: Int,
        bgRawColor: Int,
        packedAttrs: Int,
        underlineColorRaw: Int = TerminalColor.RAW_COLOR_DEFAULT,
        kittyInfo: Int = 0,
        hyperlinkUrl: String? = null,
        extraCluster: String? = null,
    ): Boolean {
        val normalizedExtra = extraCluster?.takeIf { it.isNotEmpty() }
        val oldUc = underlineColors?.get(index) ?: TerminalColor.RAW_COLOR_DEFAULT
        val oldKitty = kittyPlaceholderInfos?.get(index) ?: 0
        val oldHl = hyperlinks?.get(index)
        val oldExtra = extraClusters?.get(index)

        if (codepoints[index] == codepoint &&
            fgRaw[index] == fgRawColor &&
            bgRaw[index] == bgRawColor &&
            attrs[index] == packedAttrs &&
            oldUc == underlineColorRaw &&
            oldKitty == kittyInfo &&
            oldHl == hyperlinkUrl &&
            oldExtra == normalizedExtra
        ) {
            return false
        }

        val oldIsDefault = isCellDefault(index)
        codepoints[index] = codepoint
        fgRaw[index] = fgRawColor
        bgRaw[index] = bgRawColor
        attrs[index] = packedAttrs

        if (underlineColorRaw == TerminalColor.RAW_COLOR_DEFAULT) {
            underlineColors?.let { map ->
                map.remove(index)
                if (map.isEmpty()) underlineColors = null
            }
        } else {
            val map = underlineColors ?: HashMap<Int, Int>(4).also { underlineColors = it }
            map[index] = underlineColorRaw
        }

        if (kittyInfo == 0) {
            kittyPlaceholderInfos?.let { map ->
                map.remove(index)
                if (map.isEmpty()) kittyPlaceholderInfos = null
            }
        } else {
            val map = kittyPlaceholderInfos ?: HashMap<Int, Int>(4).also { kittyPlaceholderInfos = it }
            map[index] = kittyInfo
        }

        if (hyperlinkUrl == null) {
            hyperlinks?.let { map ->
                map.remove(index)
                if (map.isEmpty()) hyperlinks = null
            }
        } else {
            val map = hyperlinks ?: HashMap<Int, String>(4).also { hyperlinks = it }
            map[index] = hyperlinkUrl
        }

        if (normalizedExtra == null) {
            extraClusters?.let { map ->
                map.remove(index)
                if (map.isEmpty()) extraClusters = null
            }
        } else {
            val map = extraClusters ?: HashMap<Int, String>(4).also { extraClusters = it }
            map[index] = normalizedExtra
        }

        val newIsDefault = isCellDefault(index)
        if (oldIsDefault != newIsDefault) {
            if (newIsDefault) nonDefaultCells-- else nonDefaultCells++
        }
        return true
    }

    /**
     * Copies a cell from [sourceRow] at [sourceIndex] into this row at [destIndex] without allocations.
     * Safe when `sourceRow === this`.
     */
    internal fun copyCellFrom(
        destIndex: Int,
        sourceRow: TerminalRow,
        sourceIndex: Int,
    ): Boolean = setPrimitiveCell(
        index = destIndex,
        codepoint = sourceRow.codepoints[sourceIndex],
        fgRawColor = sourceRow.fgRaw[sourceIndex],
        bgRawColor = sourceRow.bgRaw[sourceIndex],
        packedAttrs = sourceRow.attrs[sourceIndex],
        underlineColorRaw = sourceRow.underlineColors?.get(sourceIndex) ?: TerminalColor.RAW_COLOR_DEFAULT,
        kittyInfo = sourceRow.kittyPlaceholderInfos?.get(sourceIndex) ?: 0,
        hyperlinkUrl = sourceRow.hyperlinks?.get(sourceIndex),
        extraCluster = sourceRow.extraClusters?.get(sourceIndex),
    )

    /**
     * Copies a slice `[sourceStart, sourceEnd)` from [sourceRow] into this row starting at [destOffset].
     */
    internal fun copyRangeFrom(
        destOffset: Int,
        sourceRow: TerminalRow,
        sourceStart: Int = 0,
        sourceEnd: Int = sourceRow.cols,
    ) {
        require(sourceRow !== this) { "copyRangeFrom does not support aliasing sourceRow === this" }
        if (sourceEnd <= sourceStart) return
        sourceRow.codepoints.copyInto(codepoints, destOffset, sourceStart, sourceEnd)
        sourceRow.fgRaw.copyInto(fgRaw, destOffset, sourceStart, sourceEnd)
        sourceRow.bgRaw.copyInto(bgRaw, destOffset, sourceStart, sourceEnd)
        sourceRow.attrs.copyInto(attrs, destOffset, sourceStart, sourceEnd)

        val delta = destOffset - sourceStart
        val count = sourceEnd - sourceStart
        clearSideTableRange(underlineColors, destOffset, destOffset + count)
        clearSideTableRange(kittyPlaceholderInfos, destOffset, destOffset + count)
        clearSideTableRange(hyperlinks, destOffset, destOffset + count)
        clearSideTableRange(extraClusters, destOffset, destOffset + count)

        sourceRow.underlineColors?.let { src ->
            for ((k, v) in src) {
                if (k in sourceStart until sourceEnd) {
                    val dst = underlineColors ?: HashMap<Int, Int>(src.size).also { underlineColors = it }
                    dst[k + delta] = v
                }
            }
        }
        sourceRow.kittyPlaceholderInfos?.let { src ->
            for ((k, v) in src) {
                if (k in sourceStart until sourceEnd) {
                    val dst = kittyPlaceholderInfos ?: HashMap<Int, Int>(src.size).also { kittyPlaceholderInfos = it }
                    dst[k + delta] = v
                }
            }
        }
        sourceRow.hyperlinks?.let { src ->
            for ((k, v) in src) {
                if (k in sourceStart until sourceEnd) {
                    val dst = hyperlinks ?: HashMap<Int, String>(src.size).also { hyperlinks = it }
                    dst[k + delta] = v
                }
            }
        }
        sourceRow.extraClusters?.let { src ->
            for ((k, v) in src) {
                if (k in sourceStart until sourceEnd) {
                    val dst = extraClusters ?: HashMap<Int, String>(src.size).also { extraClusters = it }
                    dst[k + delta] = v
                }
            }
        }
        pruneEmptySideTables()
        recalculateNonDefaultCells()
    }

    /**
     * Updates a single cell from a [TerminalCell] without incrementing [version].
     *
     * @return true if the cell was modified.
     */
    internal fun setCell(
        index: Int,
        value: TerminalCell,
    ): Boolean {
        if (value === TerminalCell.EMPTY) {
            return setPrimitiveCell(
                index = index,
                codepoint = ' '.code,
                fgRawColor = TerminalColor.RAW_COLOR_DEFAULT,
                bgRawColor = TerminalColor.RAW_COLOR_DEFAULT,
                packedAttrs = 0,
            )
        }
        val packed = packAttrs(
            bold = value.bold,
            italic = value.italic,
            underline = value.underline,
            reverse = value.reverse,
            dim = value.dim,
            blink = value.blink,
            strikethrough = value.strikethrough,
            overline = value.overline,
            conceal = value.conceal,
            width = value.width,
            isWideSpacer = value.isWideSpacer,
            underlineStyle = value.underlineStyle,
        )
        return setPrimitiveCell(
            index = index,
            codepoint = value.codepoint,
            fgRawColor = TerminalColor.toRawColorInt(value.foregroundColor),
            bgRawColor = TerminalColor.toRawColorInt(value.backgroundColor),
            packedAttrs = packed,
            underlineColorRaw = TerminalColor.toRawColorInt(value.underlineColor),
            kittyInfo = value.kittyPlaceholderInfo,
            hyperlinkUrl = value.hyperlinkUrl,
            extraCluster = value.extraCluster,
        )
    }

    internal fun incrementVersion() {
        version++
    }

    /**
     * Recalculates occupied non-default cell count following bulk operations.
     */
    fun recalculateNonDefaultCells() {
        var count = 0
        for (i in 0 until cols) {
            if (!isCellDefault(i)) {
                count++
            }
        }
        nonDefaultCells = count
    }

    fun copyInto(
        destination: Array<TerminalCell>,
        destinationOffset: Int = 0,
        startIndex: Int = 0,
        endIndex: Int = cols,
    ) {
        for (i in startIndex until endIndex) {
            destination[destinationOffset + (i - startIndex)] = get(i)
        }
    }

    fun copyOf(): Array<TerminalCell> = Array(cols) { i -> get(i) }

    fun copy(): TerminalRow {
        val copy = TerminalRow(cols)
        codepoints.copyInto(copy.codepoints)
        fgRaw.copyInto(copy.fgRaw)
        bgRaw.copyInto(copy.bgRaw)
        attrs.copyInto(copy.attrs)
        copy.underlineColors = underlineColors?.let { HashMap(it) }
        copy.kittyPlaceholderInfos = kittyPlaceholderInfos?.let { HashMap(it) }
        copy.hyperlinks = hyperlinks?.let { HashMap(it) }
        copy.extraClusters = extraClusters?.let { HashMap(it) }
        copy.isWrapped = isWrapped
        copy.wrappedForWideChar = wrappedForWideChar
        copy.nonDefaultCells = nonDefaultCells
        return copy
    }

    private fun <V> clearSideTableRange(map: MutableMap<Int, V>?, start: Int, end: Int) {
        if (map == null || map.isEmpty()) return
        val iter = map.keys.iterator()
        while (iter.hasNext()) {
            if (iter.next() in start until end) {
                iter.remove()
            }
        }
    }

    private fun pruneEmptySideTables() {
        if (underlineColors?.isEmpty() == true) underlineColors = null
        if (kittyPlaceholderInfos?.isEmpty() == true) kittyPlaceholderInfos = null
        if (hyperlinks?.isEmpty() == true) hyperlinks = null
        if (extraClusters?.isEmpty() == true) extraClusters = null
    }

    companion object {
        internal const val ATTR_BOLD: Int = TerminalEmulator.ATTR_BOLD
        internal const val ATTR_ITALIC: Int = TerminalEmulator.ATTR_ITALIC
        internal const val ATTR_UNDERLINE: Int = TerminalEmulator.ATTR_UNDERLINE
        internal const val ATTR_REVERSE: Int = TerminalEmulator.ATTR_REVERSE
        internal const val ATTR_DIM: Int = TerminalEmulator.ATTR_DIM
        internal const val ATTR_BLINK: Int = TerminalEmulator.ATTR_BLINK
        internal const val ATTR_STRIKETHROUGH: Int = TerminalEmulator.ATTR_STRIKETHROUGH
        internal const val ATTR_OVERLINE: Int = TerminalEmulator.ATTR_OVERLINE
        internal const val ATTR_CONCEAL: Int = TerminalEmulator.ATTR_CONCEAL
        internal const val ATTR_WIDE_CHAR: Int = TerminalEmulator.ATTR_WIDE_CHAR
        internal const val ATTR_WIDE_SPACER: Int = TerminalEmulator.ATTR_WIDE_SPACER
        internal const val ATTR_UNDERLINE_STYLE_SHIFT: Int = TerminalEmulator.ATTR_UNDERLINE_STYLE_SHIFT
        internal const val ATTR_UNDERLINE_STYLE_MASK: Int = TerminalEmulator.ATTR_UNDERLINE_STYLE_MASK

        private val UNDERLINE_STYLES = UnderlineStyle.entries.toTypedArray()

        internal fun packAttrs(
            bold: Boolean,
            italic: Boolean,
            underline: Boolean,
            reverse: Boolean,
            dim: Boolean,
            blink: Boolean,
            strikethrough: Boolean,
            overline: Boolean,
            conceal: Boolean,
            width: Int,
            isWideSpacer: Boolean,
            underlineStyle: UnderlineStyle,
        ): Int {
            var packed = 0
            if (bold) packed = packed or ATTR_BOLD
            if (italic) packed = packed or ATTR_ITALIC
            if (underline || underlineStyle != UnderlineStyle.NONE) packed = packed or ATTR_UNDERLINE
            if (reverse) packed = packed or ATTR_REVERSE
            if (dim) packed = packed or ATTR_DIM
            if (blink) packed = packed or ATTR_BLINK
            if (strikethrough) packed = packed or ATTR_STRIKETHROUGH
            if (overline) packed = packed or ATTR_OVERLINE
            if (conceal) packed = packed or ATTR_CONCEAL
            if (width == 2) packed = packed or ATTR_WIDE_CHAR
            if (isWideSpacer) packed = packed or ATTR_WIDE_SPACER
            if (underlineStyle != UnderlineStyle.NONE) {
                packed = packed or ((underlineStyle.ordinal and 0x7) shl ATTR_UNDERLINE_STYLE_SHIFT)
            }
            return packed
        }
    }
}
