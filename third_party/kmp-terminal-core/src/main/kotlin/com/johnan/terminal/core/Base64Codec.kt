package com.johnan.terminal.core

/**
 * Pure-KMP RFC 4648 Base64 encoder and decoder shared across core and TUI modules.
 */
object Base64Codec {
    private const val BASE64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE_TABLE = IntArray(256) { -1 }.apply {
        for (i in BASE64_CHARS.indices) {
            this[BASE64_CHARS[i].code] = i
        }
        this['='.code] = 0
    }

    /**
     * Decodes a Base64-encoded string, ignoring ASCII whitespace.
     *
     * @throws IllegalArgumentException if [src] contains invalid Base64 characters.
     */
    fun decode(src: String): ByteArray {
        val cleanSrc = src.filter { it != '\r' && it != '\n' && it != ' ' && it != '\t' }
        if (cleanSrc.isEmpty()) return ByteArray(0)

        var padding = 0
        if (cleanSrc.endsWith("==")) {
            padding = 2
        } else if (cleanSrc.endsWith("=")) {
            padding = 1
        }

        val len = cleanSrc.length
        val byteLen = (len * 6) / 8 - padding
        if (byteLen <= 0) return ByteArray(0)
        val result = ByteArray(byteLen)

        var byteIdx = 0
        var i = 0
        while (i < len - 3) {
            val c0Code = cleanSrc[i].code
            val c1Code = cleanSrc[i + 1].code
            val c2Code = cleanSrc[i + 2].code
            val c3Code = cleanSrc[i + 3].code
            if (c0Code >= 256 || c1Code >= 256 || c2Code >= 256 || c3Code >= 256) {
                throw IllegalArgumentException("Invalid Base64 character")
            }
            val c0 = DECODE_TABLE[c0Code]
            val c1 = DECODE_TABLE[c1Code]
            val c2 = DECODE_TABLE[c2Code]
            val c3 = DECODE_TABLE[c3Code]

            if (c0 == -1 || c1 == -1 || c2 == -1 || c3 == -1) {
                throw IllegalArgumentException("Invalid Base64 character")
            }

            val triplet = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3

            if (byteIdx < byteLen) result[byteIdx++] = ((triplet shl 8) ushr 24).toByte()
            if (byteIdx < byteLen) result[byteIdx++] = ((triplet shl 16) ushr 24).toByte()
            if (byteIdx < byteLen) result[byteIdx++] = ((triplet shl 24) ushr 24).toByte()
            i += 4
        }
        return result
    }

    /**
     * Encodes [bytes] as a standard padded Base64 string.
     */
    fun encode(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): String {
        if (length <= 0) return ""
        val sb = StringBuilder(((length + 2) / 3) * 4)
        appendEncoded(bytes, sb, offset, length)
        return sb.toString()
    }

    /**
     * Appends Base64-encoded [bytes] slice directly into [out] without intermediate string allocations.
     */
    fun appendEncoded(
        bytes: ByteArray,
        out: StringBuilder,
        offset: Int = 0,
        length: Int = bytes.size - offset,
    ) {
        if (length <= 0) return
        val end = (offset + length).coerceAtMost(bytes.size)
        var i = offset.coerceAtLeast(0)
        while (i < end) {
            val b0 = bytes[i++].toInt() and 0xFF
            val hasB1 = i < end
            val b1 = if (hasB1) bytes[i++].toInt() and 0xFF else 0
            val hasB2 = i < end
            val b2 = if (hasB2) bytes[i++].toInt() and 0xFF else 0

            out.append(BASE64_CHARS[b0 ushr 2])
            out.append(BASE64_CHARS[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) {
                out.append(BASE64_CHARS[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
                out.append(if (hasB2) BASE64_CHARS[b2 and 0x3F] else '=')
            } else {
                out.append("==")
            }
        }
    }
}
