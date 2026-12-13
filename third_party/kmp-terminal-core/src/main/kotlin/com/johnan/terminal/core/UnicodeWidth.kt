package com.johnan.terminal.core

/**
 * Unicode character display width and UAX #29 grapheme cluster segmentation utilities.
 */
object UnicodeWidth {
    const val ZWJ: Int = 0x200D
    const val ZWNJ: Int = 0x200C
    const val VS15: Int = 0xFE0E
    const val VS16: Int = 0xFE0F
    const val COMBINING_ENCLOSING_KEYCAP: Int = 0x20E3
    const val MAX_EXTRA_CLUSTER_CHARS: Int = 64

    private const val CLUSTER_NONE = 0
    private const val CLUSTER_NORMAL = 1
    private const val CLUSTER_EXT_PICTOGRAPHIC = 2
    private const val CLUSTER_EXT_PICTOGRAPHIC_ZWJ = 3
    private const val CLUSTER_REGIONAL_INDICATOR_ODD = 4

    private val COMBINING_MARKS_RANGES = intArrayOf(
        0x0300,
        0x036F,
        0x0483,
        0x0489,
        0x0591,
        0x05BD,
        0x05BF,
        0x05BF,
        0x05C1,
        0x05C2,
        0x05C4,
        0x05C5,
        0x05C7,
        0x05C7,
        0x0610,
        0x061A,
        0x064B,
        0x065F,
        0x0670,
        0x0670,
        0x06D6,
        0x06DC,
        0x06DF,
        0x06E4,
        0x06E7,
        0x06E8,
        0x06EA,
        0x06ED,
        0x0711,
        0x0711,
        0x0730,
        0x074A,
        0x07A6,
        0x07B0,
        0x07EB,
        0x07F3,
        0x07FD,
        0x07FD,
        0x0816,
        0x0819,
        0x081B,
        0x0823,
        0x0825,
        0x0827,
        0x0829,
        0x082D,
        0x0859,
        0x085B,
        0x0898,
        0x089F,
        0x08CA,
        0x08E1,
        0x08E3,
        0x0902,
        0x093A,
        0x093A,
        0x093C,
        0x093C,
        0x0941,
        0x0948,
        0x094D,
        0x094D,
        0x0951,
        0x0957,
        0x0962,
        0x0963,
        0x0981,
        0x0981,
        0x09BC,
        0x09BC,
        0x09C1,
        0x09C4,
        0x09CD,
        0x09CD,
        0x09E2,
        0x09E3,
        0x0A01,
        0x0A02,
        0x0A3C,
        0x0A3C,
        0x0A41,
        0x0A42,
        0x0A47,
        0x0A48,
        0x0A4B,
        0x0A4D,
        0x0A51,
        0x0A51,
        0x0A70,
        0x0A71,
        0x0A75,
        0x0A75,
        0x0A81,
        0x0A82,
        0x0ABC,
        0x0ABC,
        0x0AC1,
        0x0AC5,
        0x0AC7,
        0x0AC8,
        0x0ACD,
        0x0ACD,
        0x0AE2,
        0x0AE3,
        0x0B01,
        0x0B01,
        0x0B3C,
        0x0B3C,
        0x0B3F,
        0x0B3F,
        0x0B41,
        0x0B44,
        0x0B4D,
        0x0B4D,
        0x0B55,
        0x0B56,
        0x0B62,
        0x0B63,
        0x0B82,
        0x0B82,
        0x0BC0,
        0x0BC0,
        0x0BCD,
        0x0BCD,
        0x0C00,
        0x0C00,
        0x0C04,
        0x0C04,
        0x0C3C,
        0x0C3C,
        0x0C3E,
        0x0C40,
        0x0C46,
        0x0C48,
        0x0C4A,
        0x0C4D,
        0x0C55,
        0x0C56,
        0x0C62,
        0x0C63,
        0x0C81,
        0x0C81,
        0x0CBC,
        0x0CBC,
        0x0CBF,
        0x0CBF,
        0x0CC6,
        0x0CC6,
        0x0CCC,
        0x0CCD,
        0x0CE2,
        0x0CE3,
        0x0D00,
        0x0D01,
        0x0D3B,
        0x0D3C,
        0x0D41,
        0x0D44,
        0x0D4D,
        0x0D4D,
        0x0D62,
        0x0D63,
        0x0DCA,
        0x0DCA,
        0x0DD2,
        0x0DD4,
        0x0DD6,
        0x0DD6,
        0x0E31,
        0x0E31,
        0x0E34,
        0x0E3A,
        0x0E47,
        0x0E4E,
        0x0EB1,
        0x0EB1,
        0x0EB4,
        0x0EBC,
        0x0EC8,
        0x0ECE,
        0x0F18,
        0x0F19,
        0x0F35,
        0x0F35,
        0x0F37,
        0x0F37,
        0x0F39,
        0x0F39,
        0x0F71,
        0x0F7E,
        0x0F80,
        0x0F84,
        0x0F86,
        0x0F87,
        0x0F8D,
        0x0F97,
        0x0F99,
        0x0FBC,
        0x0FC6,
        0x0FC6,
        0x102D,
        0x1030,
        0x1032,
        0x1037,
        0x1039,
        0x103A,
        0x103D,
        0x103E,
        0x1058,
        0x1059,
        0x105E,
        0x1060,
        0x1071,
        0x1074,
        0x1082,
        0x1082,
        0x1085,
        0x1086,
        0x108D,
        0x108D,
        0x109D,
        0x109D,
        0x135D,
        0x135F,
        0x1712,
        0x1714,
        0x1732,
        0x1733,
        0x1752,
        0x1753,
        0x1772,
        0x1773,
        0x17B4,
        0x17B5,
        0x17B7,
        0x17BD,
        0x17C6,
        0x17C6,
        0x17C9,
        0x17D3,
        0x17DD,
        0x17DD,
        0x180B,
        0x180D,
        0x180F,
        0x180F,
        0x1885,
        0x1886,
        0x18A9,
        0x18A9,
        0x1920,
        0x1922,
        0x1927,
        0x1928,
        0x1932,
        0x1932,
        0x1939,
        0x193B,
        0x1A17,
        0x1A18,
        0x1A1B,
        0x1A1B,
        0x1A56,
        0x1A56,
        0x1A58,
        0x1A5E,
        0x1A60,
        0x1A60,
        0x1A62,
        0x1A62,
        0x1A65,
        0x1A6C,
        0x1A73,
        0x1A7C,
        0x1A7F,
        0x1A7F,
        0x1AB0,
        0x1ACE,
        0x1B00,
        0x1B03,
        0x1B34,
        0x1B34,
        0x1B36,
        0x1B3A,
        0x1B3C,
        0x1B3C,
        0x1B42,
        0x1B42,
        0x1B6B,
        0x1B73,
        0x1B80,
        0x1B81,
        0x1BA2,
        0x1BA5,
        0x1BA8,
        0x1BA9,
        0x1BAB,
        0x1BAD,
        0x1BE6,
        0x1BE6,
        0x1BE8,
        0x1BE9,
        0x1BED,
        0x1BED,
        0x1BEF,
        0x1BF1,
        0x1C2C,
        0x1C33,
        0x1C36,
        0x1C37,
        0x1CD0,
        0x1CD2,
        0x1CD4,
        0x1CE0,
        0x1CE2,
        0x1CE8,
        0x1CED,
        0x1CED,
        0x1CF4,
        0x1CF4,
        0x1CF8,
        0x1CF9,
        0x1DC0,
        0x1DFF,
        0x20D0,
        0x20F0,
        0x2CEF,
        0x2CF1,
        0x2D7F,
        0x2D7F,
        0x2DE0,
        0x2DFF,
        0x302A,
        0x302D,
        0x3099,
        0x309A,
        0xA66F,
        0xA672,
        0xA674,
        0xA67D,
        0xA69E,
        0xA69F,
        0xA6F0,
        0xA6F1,
        0xA802,
        0xA802,
        0xA806,
        0xA806,
        0xA80B,
        0xA80B,
        0xA825,
        0xA826,
        0xA82C,
        0xA82C,
        0xA8C4,
        0xA8C5,
        0xA8E0,
        0xA8F1,
        0xA8FF,
        0xA8FF,
        0xA926,
        0xA92D,
        0xA947,
        0xA951,
        0xA980,
        0xA982,
        0xA9B3,
        0xA9B3,
        0xA9B6,
        0xA9B9,
        0xA9BC,
        0xA9BD,
        0xA9E5,
        0xA9E5,
        0xAA29,
        0xAA2E,
        0xAA31,
        0xAA32,
        0xAA35,
        0xAA36,
        0xAA43,
        0xAA43,
        0xAA4C,
        0xAA4C,
        0xAA7C,
        0xAA7C,
        0xAAB0,
        0xAAB0,
        0xAAB2,
        0xAAB4,
        0xAAB7,
        0xAAB8,
        0xAABE,
        0xAABF,
        0xAAC1,
        0xAAC1,
        0xAAEC,
        0xAAED,
        0xAAF6,
        0xAAF6,
        0xABE5,
        0xABE5,
        0xABE8,
        0xABE8,
        0xABED,
        0xABED,
        0xFB1E,
        0xFB1E,
        0xFE00,
        0xFE0F,
        0xFE20,
        0xFE2F,
        0x101FD,
        0x101FD,
        0x102E0,
        0x102E0,
        0x10376,
        0x1037A,
        0x10A01,
        0x10A03,
        0x10A05,
        0x10A06,
        0x10A0C,
        0x10A0F,
        0x10A38,
        0x10A3A,
        0x10A3F,
        0x10A3F,
        0x1D167,
        0x1D169,
        0x1D17B,
        0x1D182,
        0x1D185,
        0x1D18B,
        0x1D1AA,
        0x1D1AD,
        0x1D242,
        0x1D244,
        0xE0020,
        0xE007F,
        0xE0100,
        0xE01EF,
    )

    private val EMOJI_MODIFIER_BASE_RANGES = intArrayOf(
        0x261D,
        0x261D,
        0x26F9,
        0x26F9,
        0x270A,
        0x270D,
        0x1F385,
        0x1F385,
        0x1F3C2,
        0x1F3C4,
        0x1F3C7,
        0x1F3C7,
        0x1F3CA,
        0x1F3CC,
        0x1F442,
        0x1F443,
        0x1F446,
        0x1F450,
        0x1F466,
        0x1F478,
        0x1F47C,
        0x1F47C,
        0x1F481,
        0x1F483,
        0x1F485,
        0x1F487,
        0x1F48F,
        0x1F48F,
        0x1F491,
        0x1F491,
        0x1F4AA,
        0x1F4AA,
        0x1F574,
        0x1F575,
        0x1F57A,
        0x1F57A,
        0x1F590,
        0x1F590,
        0x1F595,
        0x1F596,
        0x1F645,
        0x1F647,
        0x1F64B,
        0x1F64F,
        0x1F6A3,
        0x1F6A3,
        0x1F6B4,
        0x1F6B6,
        0x1F6C0,
        0x1F6C0,
        0x1F6CC,
        0x1F6CC,
        0x1F90C,
        0x1F90C,
        0x1F90F,
        0x1F90F,
        0x1F918,
        0x1F91F,
        0x1F926,
        0x1F926,
        0x1F930,
        0x1F939,
        0x1F93C,
        0x1F93E,
        0x1F977,
        0x1F977,
        0x1F9B5,
        0x1F9B6,
        0x1F9B8,
        0x1F9B9,
        0x1F9BB,
        0x1F9BB,
        0x1F9CD,
        0x1F9CF,
        0x1F9D1,
        0x1F9DD,
        0x1FAC3,
        0x1FAC5,
        0x1FAF0,
        0x1FAF8,
    )

    private fun isInRanges(cp: Int, ranges: IntArray): Boolean {
        var low = 0
        var high = (ranges.size ushr 1) - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val base = mid shl 1
            val start = ranges[base]
            val end = ranges[base + 1]
            when {
                cp < start -> high = mid - 1
                cp > end -> low = mid + 1
                else -> return true
            }
        }
        return false
    }

    fun wcwidth(codepoint: Int): Int = when {
        codepoint == KITTY_PLACEHOLDER_CODEPOINT -> 1
        KittyUnicodePlaceholders.diacriticToIndex(codepoint) >= 0 -> 0
        codepoint == 0 ||
            codepoint < 0x20 ||
            codepoint in 0x7F..0x9F ||
            codepoint == ZWJ ||
            codepoint == ZWNJ ||
            codepoint == 0x200B ||
            codepoint == 0xFEFF ||
            codepoint in 0xFE00..0xFE0F ||
            codepoint in 0xE0100..0xE01EF ||
            codepoint in 0xE0020..0xE007F ||
            codepoint in 0x1160..0x11FF ||
            codepoint in 0xD7B0..0xD7FF ||
            isInRanges(codepoint, COMBINING_MARKS_RANGES) -> 0
        codepoint in 0x1100..0x115F ||
            codepoint == 0x2329 ||
            codepoint == 0x232A ||
            codepoint in 0x231A..0x231B ||
            codepoint in 0x23E9..0x23F3 ||
            codepoint in 0x23F8..0x23FA ||
            codepoint in 0x25FD..0x25FE ||
            codepoint in 0x2614..0x2615 ||
            codepoint in 0x2648..0x2653 ||
            codepoint == 0x267F ||
            codepoint == 0x2693 ||
            codepoint == 0x26A1 ||
            codepoint in 0x26AA..0x26AB ||
            codepoint in 0x26BD..0x26BE ||
            codepoint in 0x26C4..0x26C5 ||
            codepoint == 0x26CE ||
            codepoint == 0x26D4 ||
            codepoint == 0x26EA ||
            codepoint in 0x26F2..0x26F3 ||
            codepoint == 0x26F5 ||
            codepoint == 0x26FA ||
            codepoint == 0x26FD ||
            codepoint == 0x2705 ||
            codepoint in 0x270A..0x270B ||
            codepoint == 0x2728 ||
            codepoint == 0x274C ||
            codepoint == 0x274E ||
            codepoint in 0x2753..0x2755 ||
            codepoint == 0x2757 ||
            codepoint in 0x2795..0x2797 ||
            codepoint == 0x27B0 ||
            codepoint == 0x27BF ||
            codepoint in 0x2B1B..0x2B1C ||
            codepoint == 0x2B50 ||
            codepoint == 0x2B55 ||
            codepoint in 0x2E80..0x303E ||
            codepoint in 0x3040..0xA4CF ||
            codepoint in 0xAC00..0xD7A3 ||
            codepoint in 0xF900..0xFAFF ||
            codepoint in 0xFE10..0xFE19 ||
            codepoint in 0xFE30..0xFE6F ||
            codepoint in 0xFF00..0xFF60 ||
            codepoint in 0xFFE0..0xFFE6 ||
            codepoint in 0x1F000..0x1FAFF ||
            codepoint in 0x20000..0x3FFFD -> 2
        else -> 1
    }

    /** Returns true for UAX #29 Extend/combining codepoints (`ZWJ` is handled separately for GB11). */
    fun isGraphemeExtend(codepoint: Int): Boolean =
        codepoint == ZWNJ ||
            codepoint == 0x200B ||
            codepoint == 0xFEFF ||
            codepoint in 0xFE00..0xFE0F ||
            codepoint in 0xE0100..0xE01EF ||
            codepoint in 0xE0020..0xE007F ||
            codepoint in 0x1160..0x11FF ||
            codepoint in 0xD7B0..0xD7FF ||
            KittyUnicodePlaceholders.diacriticToIndex(codepoint) >= 0 ||
            isInRanges(codepoint, COMBINING_MARKS_RANGES)

    fun isRegionalIndicator(codepoint: Int): Boolean = codepoint in 0x1F1E6..0x1F1FF

    fun isEmojiModifier(codepoint: Int): Boolean = codepoint in 0x1F3FB..0x1F3FF

    fun isEmojiModifierBase(codepoint: Int): Boolean = isInRanges(codepoint, EMOJI_MODIFIER_BASE_RANGES)

    fun isExtendedPictographic(codepoint: Int): Boolean {
        if (isRegionalIndicator(codepoint) || isEmojiModifier(codepoint)) return false
        return when (codepoint) {
            0x00A9,
            0x00AE,
            0x203C,
            0x2049,
            0x2122,
            0x2139,
            in 0x2194..0x2199,
            in 0x21A9..0x21AA,
            in 0x231A..0x231B,
            0x2328,
            0x23CF,
            in 0x23E9..0x23F3,
            in 0x23F8..0x23FA,
            0x24C2,
            in 0x25AA..0x25AB,
            0x25B6,
            0x25C0,
            in 0x25FB..0x25FE,
            in 0x2600..0x27BF,
            in 0x2934..0x2935,
            in 0x2B05..0x2B07,
            in 0x2B1B..0x2B1C,
            0x2B50,
            0x2B55,
            0x3030,
            0x303D,
            0x3297,
            0x3299,
            in 0x1F000..0x1FAFF -> true
            else -> false
        }
    }

    fun canPromoteWithVs16(codepoint: Int): Boolean =
        wcwidth(codepoint) == 1 &&
            (isExtendedPictographic(codepoint) || codepoint == 0x23 || codepoint == 0x2A || codepoint in 0x30..0x39)

    fun canDemoteWithVs15(codepoint: Int): Boolean = wcwidth(codepoint) == 2 && isExtendedPictographic(codepoint)

    fun appendCodepoint(sb: StringBuilder, codepoint: Int) {
        if (codepoint <= 0xFFFF) {
            sb.append(codepoint.toChar())
        } else {
            val high = ((codepoint - 0x10000) shr 10) + 0xD800
            val low = ((codepoint - 0x10000) and 0x3FF) + 0xDC00
            sb.append(high.toChar())
            sb.append(low.toChar())
        }
    }

    /**
     * Iterates grapheme clusters in [text], invoking [action] with `(baseCodepoint, extraCluster, width)`
     * for each cluster. Iteration stops early if [action] returns `false`.
     */
    fun forEachGraphemeCluster(
        text: CharSequence,
        graphemeClusteringEnabled: Boolean = true,
        action: (baseCodepoint: Int, extraCluster: String?, width: Int) -> Boolean,
    ) {
        val len = text.length
        if (len == 0) return

        var hasCluster = false
        var baseCp = 0
        var clusterW = 0
        var extraSb: StringBuilder? = null
        var clusterState = CLUSTER_NONE
        var canAcceptSkinTone = false

        fun appendExtra(cp: Int) {
            val needed = if (cp <= 0xFFFF) 1 else 2
            val sb = extraSb ?: StringBuilder().also { extraSb = it }
            if (sb.length + needed <= MAX_EXTRA_CLUSTER_CHARS) {
                appendCodepoint(sb, cp)
            }
        }

        fun flush(): Boolean {
            if (!hasCluster) return true
            val extra = extraSb?.takeIf { it.isNotEmpty() }?.toString()
            val cont = action(baseCp, extra, clusterW)
            hasCluster = false
            extraSb?.clear()
            clusterState = CLUSTER_NONE
            canAcceptSkinTone = false
            return cont
        }

        var i = 0
        while (i < len) {
            val c0 = text[i]
            val cp = if (c0.isHighSurrogate() && i + 1 < len && text[i + 1].isLowSurrogate()) {
                val high = c0.code
                val low = text[i + 1].code
                i += 2
                ((high - 0xD800) shl 10) + (low - 0xDC00) + 0x10000
            } else {
                i++
                c0.code
            }

            val w = wcwidth(cp)
            if (w <= 0) {
                if (cp == 0 || cp < 0x20 || cp in 0x7F..0x9F) {
                    if (!flush()) return
                    continue
                }
                if (!hasCluster) continue

                when (cp) {
                    VS16 -> {
                        appendExtra(cp)
                        if (graphemeClusteringEnabled && clusterW == 1 && canPromoteWithVs16(baseCp)) {
                            clusterW = 2
                        }
                        if (isExtendedPictographic(baseCp)) {
                            clusterState = CLUSTER_EXT_PICTOGRAPHIC
                        }
                    }
                    VS15 -> {
                        val hadNoExtra = extraSb == null || extraSb!!.isEmpty()
                        appendExtra(cp)
                        if (hadNoExtra && graphemeClusteringEnabled && clusterW == 2 && canDemoteWithVs15(baseCp)) {
                            clusterW = 1
                        }
                    }
                    ZWJ -> {
                        appendExtra(cp)
                        if (graphemeClusteringEnabled && clusterState == CLUSTER_EXT_PICTOGRAPHIC) {
                            clusterState = CLUSTER_EXT_PICTOGRAPHIC_ZWJ
                        }
                    }
                    else -> appendExtra(cp)
                }
                continue
            }

            if (hasCluster && graphemeClusteringEnabled) {
                if (clusterState == CLUSTER_EXT_PICTOGRAPHIC_ZWJ && isExtendedPictographic(cp)) {
                    appendExtra(cp)
                    if (clusterW == 1) {
                        clusterW = 2
                    }
                    clusterState = CLUSTER_EXT_PICTOGRAPHIC
                    canAcceptSkinTone = isEmojiModifierBase(cp)
                    continue
                }
                if (isEmojiModifier(cp) && canAcceptSkinTone) {
                    appendExtra(cp)
                    if (clusterW == 1) {
                        clusterW = 2
                    }
                    canAcceptSkinTone = false
                    continue
                }
                if (clusterState == CLUSTER_REGIONAL_INDICATOR_ODD && isRegionalIndicator(cp)) {
                    appendExtra(cp)
                    clusterState = CLUSTER_NORMAL
                    continue
                }
            }

            if (!flush()) return
            hasCluster = true
            baseCp = cp
            clusterW = w
            canAcceptSkinTone = isEmojiModifierBase(cp)
            clusterState = when {
                isRegionalIndicator(cp) -> CLUSTER_REGIONAL_INDICATOR_ODD
                isExtendedPictographic(cp) -> CLUSTER_EXT_PICTOGRAPHIC
                else -> CLUSTER_NORMAL
            }
        }

        flush()
    }

    fun clusterWidth(text: CharSequence, graphemeClusteringEnabled: Boolean = true): Int {
        var total = 0
        forEachGraphemeCluster(text, graphemeClusteringEnabled) { _, _, width ->
            total += width
            true
        }
        return total
    }
}
