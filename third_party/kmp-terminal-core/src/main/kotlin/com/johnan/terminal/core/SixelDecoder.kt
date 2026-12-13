package com.johnan.terminal.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Decoded DEC Sixel image rasterized into 32-bit RGBA bytes.
 *
 * @property widthPx Raster width in pixels.
 * @property heightPx Raster height in pixels.
 * @property rgbaBytes Tightly packed RGBA byte array (`widthPx * heightPx * 4`).
 * @property finalCursorY Final Sixel graphics Y offset after decoding.
 */
data class DecodedSixelImage(
    val widthPx: Int,
    val heightPx: Int,
    val rgbaBytes: ByteArray,
    val finalCursorY: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedSixelImage) return false
        return widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            finalCursorY == other.finalCursorY &&
            rgbaBytes.contentEquals(other.rgbaBytes)
    }

    override fun hashCode(): Int {
        var result = widthPx
        result = 31 * result + heightPx
        result = 31 * result + finalCursorY
        result = 31 * result + rgbaBytes.contentHashCode()
        return result
    }
}

/**
 * Pure-KMP two-pass DEC Sixel decoder (`DCS P1;P2;P3 q <data> ST`).
 *
 * Pass 1 scans dimensions, raster attributes (`"`), and repeat counts (`!`) with zero pixel allocation
 * to enforce [maxImageMemoryBytes] before allocating the RGBA buffer in Pass 2.
 */
object SixelDecoder {
    private const val MAX_COLOR_REGISTERS = 1024

    private val VT340_DEFAULT_PALETTE = intArrayOf(
        0x000000, // 0: black
        0x3333CC, // 1: blue
        0xCC2121, // 2: red
        0x33CC33, // 3: green
        0xCC33CC, // 4: magenta
        0x33CCCC, // 5: cyan
        0xCCCC33, // 6: yellow
        0x878787, // 7: gray 50%
        0x424242, // 8: gray 25%
        0x545499, // 9: light blue
        0x994242, // 10: light red
        0x549954, // 11: light green
        0x995499, // 12: light magenta
        0x549999, // 13: light cyan
        0x999954, // 14: light yellow
        0xCCCCCC, // 15: gray 80%
    )

    /**
     * Decodes a Sixel data stream (the payload after `q` up to `ST`).
     *
     * @param data Sixel command stream.
     * @param backgroundSelect DCS `P2` parameter (`1` = transparent background, `0` or `2` = fill with [backgroundRgb]).
     * @param backgroundRgb 24-bit `0xRRGGBB` background fill color used when `backgroundSelect != 1`.
     * @param maxImageMemoryBytes Maximum allowed RGBA byte allocation.
     * @return Decoded RGBA image, or `null` if empty or exceeding [maxImageMemoryBytes].
     */
    fun decode(
        data: String,
        backgroundSelect: Int = 0,
        backgroundRgb: Int = 0x000000,
        maxImageMemoryBytes: Int = 32 * 1024 * 1024,
    ): DecodedSixelImage? {
        if (data.isEmpty() || maxImageMemoryBytes <= 0) return null

        val maxBudgetBytes = maxImageMemoryBytes.toLong()
        val bounds = measureBounds(data, maxBudgetBytes) ?: return null
        val width = bounds.width
        val height = bounds.height
        if (width <= 0 || height <= 0) return null
        val totalBytes = width.toLong() * height.toLong() * 4L
        if (totalBytes > maxBudgetBytes || totalBytes > Int.MAX_VALUE) return null

        val rgba = ByteArray(totalBytes.toInt())
        if (backgroundSelect != 1) {
            val bgR = ((backgroundRgb shr 16) and 0xFF).toByte()
            val bgG = ((backgroundRgb shr 8) and 0xFF).toByte()
            val bgB = (backgroundRgb and 0xFF).toByte()
            val bgA = 0xFF.toByte()
            var p = 0
            while (p < rgba.size) {
                rgba[p++] = bgR
                rgba[p++] = bgG
                rgba[p++] = bgB
                rgba[p++] = bgA
            }
        }

        val palette = createDefaultPalette()
        var activeColorReg = 0
        var curX = 0
        var curY = 0
        val len = data.length
        var i = 0

        while (i < len) {
            when (val ch = data[i]) {
                '$' -> {
                    curX = 0
                    i++
                }
                '-' -> {
                    curX = 0
                    curY += 6
                    i++
                }
                '"' -> {
                    i++
                    i = skipParams(data, i)
                }
                '#' -> {
                    i++
                    val (nextIdx, params) = parseParams(data, i)
                    i = nextIdx
                    if (params.isNotEmpty()) {
                        val reg = params[0].coerceIn(0, MAX_COLOR_REGISTERS - 1)
                        activeColorReg = reg
                        if (params.size >= 5) {
                            val space = params[1]
                            val px = params[2]
                            val py = params[3]
                            val pz = params[4]
                            when (space) {
                                1 -> palette[reg] = decHlsToRgb(px, py, pz)
                                2 -> {
                                    val r = (px.coerceIn(0, 100) * 255 + 50) / 100
                                    val g = (py.coerceIn(0, 100) * 255 + 50) / 100
                                    val b = (pz.coerceIn(0, 100) * 255 + 50) / 100
                                    palette[reg] = (r shl 16) or (g shl 8) or b
                                }
                            }
                        }
                    }
                }
                '!' -> {
                    i++
                    var count = 0L
                    var hasDigits = false
                    while (i < len && data[i] in '0'..'9') {
                        hasDigits = true
                        count = (count * 10L + (data[i] - '0')).coerceAtMost(width.toLong() + 1L)
                        i++
                    }
                    val repeatCount = if (!hasDigits || count == 0L) 1 else count.toInt()
                    if (i < len && data[i] in '?'..'~') {
                        val bits = data[i].code - 0x3F
                        drawSixelSpan(rgba, width, height, curX, curY, repeatCount, bits, palette[activeColorReg])
                        curX = (curX.toLong() + repeatCount.toLong()).coerceAtMost(width.toLong()).toInt()
                        i++
                    }
                }
                in '?'..'~' -> {
                    val bits = ch.code - 0x3F
                    drawSixelSpan(rgba, width, height, curX, curY, 1, bits, palette[activeColorReg])
                    if (curX < width) {
                        curX++
                    }
                    i++
                }
                else -> i++
            }
        }

        return DecodedSixelImage(
            widthPx = width,
            heightPx = height,
            rgbaBytes = rgba,
            finalCursorY = curY,
        )
    }

    private data class Bounds(
        val width: Int,
        val height: Int,
    )

    private fun measureBounds(data: String, maxBudgetBytes: Long): Bounds? {
        var curX = 0L
        var curY = 0L
        var maxX = 0L
        var maxY = 0L
        var rasterW = 0L
        var rasterH = 0L
        val len = data.length
        var i = 0

        while (i < len) {
            when (data[i]) {
                '$' -> {
                    curX = 0L
                    i++
                }
                '-' -> {
                    curX = 0L
                    curY += 6L
                    if (curY > maxBudgetBytes) return null
                    i++
                }
                '"' -> {
                    i++
                    val (nextIdx, params) = parseParams(data, i)
                    i = nextIdx
                    if (params.size >= 3 && params[2] > 0) {
                        rasterW = maxOf(rasterW, params[2].toLong())
                    }
                    if (params.size >= 4 && params[3] > 0) {
                        rasterH = maxOf(rasterH, params[3].toLong())
                    }
                }
                '#' -> {
                    i++
                    i = skipParams(data, i)
                }
                '!' -> {
                    i++
                    var count = 0L
                    var hasDigits = false
                    while (i < len && data[i] in '0'..'9') {
                        hasDigits = true
                        count = count * 10L + (data[i] - '0')
                        if (count * 4L > maxBudgetBytes) return null
                        i++
                    }
                    val repeatCount = if (!hasDigits || count == 0L) 1L else count
                    if (i < len && data[i] in '?'..'~') {
                        curX += repeatCount
                        if (curX > maxX) maxX = curX
                        val bandEnd = curY + 6L
                        if (bandEnd > maxY) maxY = bandEnd
                        if (maxX * maxOf(rasterH, maxY) * 4L > maxBudgetBytes) return null
                        i++
                    }
                }
                in '?'..'~' -> {
                    curX++
                    if (curX > maxX) maxX = curX
                    val bandEnd = curY + 6L
                    if (bandEnd > maxY) maxY = bandEnd
                    if (maxX * maxOf(rasterH, maxY) * 4L > maxBudgetBytes) return null
                    i++
                }
                else -> i++
            }
        }

        val width = maxOf(rasterW, maxX)
        val height = maxOf(rasterH, maxY)
        if (width <= 0L || height <= 0L || width > Int.MAX_VALUE || height > Int.MAX_VALUE) {
            return null
        }
        return Bounds(width.toInt(), height.toInt())
    }

    private fun drawSixelSpan(
        rgba: ByteArray,
        width: Int,
        height: Int,
        startX: Int,
        startY: Int,
        repeatCount: Int,
        bits: Int,
        rgb: Int,
    ) {
        if (bits == 0 || startX >= width || repeatCount <= 0) return
        val endX = minOf(width, startX + repeatCount)
        if (endX <= startX) return
        val r = ((rgb shr 16) and 0xFF).toByte()
        val g = ((rgb shr 8) and 0xFF).toByte()
        val b = (rgb and 0xFF).toByte()
        val a = 0xFF.toByte()

        for (bit in 0 until 6) {
            if ((bits and (1 shl bit)) == 0) continue
            val py = startY + bit
            if (py !in 0 until height) continue
            var offset = (py * width + startX) * 4
            for (px in startX until endX) {
                rgba[offset++] = r
                rgba[offset++] = g
                rgba[offset++] = b
                rgba[offset++] = a
            }
        }
    }

    private fun parseParams(data: String, startIndex: Int): Pair<Int, List<Int>> {
        val params = ArrayList<Int>(5)
        var i = startIndex
        val len = data.length
        var current = 0
        var hasDigit = false
        while (i < len) {
            val ch = data[i]
            when {
                ch in '0'..'9' -> {
                    current = (current * 10 + (ch - '0')).coerceAtMost(1_000_000)
                    hasDigit = true
                    i++
                }
                ch == ';' -> {
                    params.add(if (hasDigit) current else 0)
                    current = 0
                    hasDigit = false
                    i++
                }
                else -> break
            }
        }
        if (hasDigit || params.isNotEmpty()) {
            params.add(if (hasDigit) current else 0)
        }
        return i to params
    }

    private fun skipParams(data: String, startIndex: Int): Int {
        var i = startIndex
        val len = data.length
        while (i < len) {
            val ch = data[i]
            if (ch in '0'..'9' || ch == ';') {
                i++
            } else {
                break
            }
        }
        return i
    }

    private fun createDefaultPalette(): IntArray {
        val palette = IntArray(MAX_COLOR_REGISTERS)
        for (i in VT340_DEFAULT_PALETTE.indices) {
            palette[i] = VT340_DEFAULT_PALETTE[i]
        }
        for (i in VT340_DEFAULT_PALETTE.size until MAX_COLOR_REGISTERS) {
            palette[i] = TerminalColor.get256Rgb(i and 0xFF)
        }
        return palette
    }

    /**
     * Converts DEC Sixel HLS (`hue` 0..360 where 0°=Blue, 120°=Red, 240°=Green;
     * `lightness` 0..100; `saturation` 0..100) into 24-bit `0xRRGGBB`.
     */
    internal fun decHlsToRgb(hue: Int, lightness: Int, saturation: Int): Int {
        val l = lightness.coerceIn(0, 100) / 100.0
        val s = saturation.coerceIn(0, 100) / 100.0
        if (s <= 0.0) {
            val v = (l * 255.0).roundToInt().coerceIn(0, 255)
            return (v shl 16) or (v shl 8) or v
        }
        // DEC Sixel offsets hue by +240 deg relative to standard HSL (0=Red, 120=Green, 240=Blue).
        val stdHue = ((hue % 360) + 360 + 240) % 360
        val c = (1.0 - abs(2.0 * l - 1.0)) * s
        val hPrime = stdHue / 60.0
        val x = c * (1.0 - abs((hPrime % 2.0) - 1.0))
        val m = l - c / 2.0
        val (r1, g1, b1) = when {
            hPrime < 1.0 -> Triple(c, x, 0.0)
            hPrime < 2.0 -> Triple(x, c, 0.0)
            hPrime < 3.0 -> Triple(0.0, c, x)
            hPrime < 4.0 -> Triple(0.0, x, c)
            hPrime < 5.0 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        val r = ((r1 + m) * 255.0).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255.0).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255.0).roundToInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }
}
