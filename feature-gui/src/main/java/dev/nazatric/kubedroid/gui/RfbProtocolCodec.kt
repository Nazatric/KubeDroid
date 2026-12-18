package dev.nazatric.kubedroid.gui

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** Byte-level helpers for the MIT-clean RFC 6143 RFB client. */
object RfbProtocolCodec {
    const val RAW = 0
    const val COPY_RECT = 1
    const val ZLIB = 6
    const val DESKTOP_SIZE = -223

    fun negotiateProtocolVersion(serverBanner: String): String {
        require(serverBanner.startsWith("RFB ") && serverBanner.endsWith('\n')) { "Invalid RFB version banner" }
        val match = Regex("RFB (\\d{3})\\.(\\d{3})\\n").matchEntire(serverBanner)
            ?: throw IllegalArgumentException("Invalid RFB version banner")
        val major = match.groupValues[1].toInt()
        val minor = match.groupValues[2].toInt()
        require(major == 3) { "Unsupported RFB version" }
        return when {
            minor >= 8 -> "RFB 003.008\n"
            minor >= 7 -> "RFB 003.007\n"
            else -> "RFB 003.003\n"
        }
    }

    fun vncAuthEncryptChallenge(password: String, challenge16Bytes: ByteArray): ByteArray {
        require(challenge16Bytes.size == 16) { "VNC challenge must contain 16 bytes" }
        val rawKey = ByteArray(8)
        password.toByteArray(Charsets.ISO_8859_1).copyInto(rawKey, endIndex = minOf(password.toByteArray(Charsets.ISO_8859_1).size, 8))
        val key = rawKey.map(::reverseBits).toByteArray()
        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "DES"))
        return cipher.doFinal(challenge16Bytes)
    }

    fun encodeSetPixelFormat32BppRgbx(): ByteArray = byteArrayOf(
        0, 0, 0, 0, // message type and padding
        32, 24, 0, 1, // bpp, depth, little endian, true colour
        0, 255.toByte(), 0, 255.toByte(), 0, 255.toByte(), // channel maxima
        16, 8, 0, 0, 0, 0, // channel shifts and padding
    )

    fun encodeSetEncodings(encodings: IntArray): ByteArray {
        require(encodings.size <= 65_535)
        val output = ByteBuffer.allocate(4 + encodings.size * 4).order(ByteOrder.BIG_ENDIAN)
        output.put(2).put(0).putShort(encodings.size.toShort())
        encodings.forEach(output::putInt)
        return output.array()
    }

    fun encodeFramebufferUpdateRequest(incremental: Boolean, x: Int, y: Int, width: Int, height: Int): ByteArray =
        ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN).apply {
            put(3).put(if (incremental) 1 else 0)
            putShort(clampU16(x).toShort()); putShort(clampU16(y).toShort())
            putShort(clampU16(width).toShort()); putShort(clampU16(height).toShort())
        }.array()

    fun encodePointerEvent(buttonMask: Int, x: Int, y: Int): ByteArray = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN).apply {
        put(5).put(buttonMask.coerceIn(0, 255).toByte())
        putShort(clampU16(x).toShort()); putShort(clampU16(y).toShort())
    }.array()

    fun encodeKeyEvent(down: Boolean, keysym: Int): ByteArray = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).apply {
        put(4).put(if (down) 1 else 0).putShort(0).putInt(keysym)
    }.array()

    fun charAndKeyToX11Keysym(char: Char?, key: String? = null, ctrl: Boolean = false): Int? {
        key?.let {
            when (it.lowercase()) {
                "enter" -> return 0xff0d
                "backspace" -> return 0xff08
                "tab" -> return 0xff09
                "escape" -> return 0xff1b
                "left" -> return 0xff51
                "up" -> return 0xff52
                "right" -> return 0xff53
                "down" -> return 0xff54
                "delete" -> return 0xffff
                "home" -> return 0xff50
                "end" -> return 0xff57
            }
        }
        if (char == null) return null
        if (ctrl && char.lowercaseChar() in 'a'..'z') return char.lowercaseChar().code - 'a'.code + 1
        return char.code.takeIf { it in 0x20..0x7e || it in 0xa0..0xff }
    }

    fun applyRawRect(frame: IntArray, frameWidth: Int, frameHeight: Int, x: Int, y: Int, width: Int, height: Int, bytes: ByteArray): Boolean {
        if (!rectFits(frame, frameWidth, frameHeight, x, y, width, height) || width.toLong() * height.toLong() * 4L != bytes.size.toLong()) return false
        var offset = 0
        for (row in 0 until height) for (column in 0 until width) {
            val blue = bytes[offset++].toInt() and 0xff
            val green = bytes[offset++].toInt() and 0xff
            val red = bytes[offset++].toInt() and 0xff
            offset++ // unused X channel
            frame[(y + row) * frameWidth + x + column] = (0xff shl 24) or (red shl 16) or (green shl 8) or blue
        }
        return true
    }

    fun applyCopyRect(frame: IntArray, frameWidth: Int, frameHeight: Int, x: Int, y: Int, width: Int, height: Int, sourceX: Int, sourceY: Int): Boolean {
        if (!rectFits(frame, frameWidth, frameHeight, x, y, width, height) ||
            !rectFits(frame, frameWidth, frameHeight, sourceX, sourceY, width, height)) return false
        val copy = Array(height) { row -> frame.copyOfRange((sourceY + row) * frameWidth + sourceX, (sourceY + row) * frameWidth + sourceX + width) }
        copy.forEachIndexed { row, pixels -> pixels.copyInto(frame, (y + row) * frameWidth + x) }
        return true
    }

    fun applyZlibRect(
        frame: IntArray, frameWidth: Int, frameHeight: Int, x: Int, y: Int, width: Int, height: Int,
        compressed: ByteArray, inflater: Inflater,
    ): Boolean {
        if (!rectFits(frame, frameWidth, frameHeight, x, y, width, height)) return false
        val expected = width.toLong() * height.toLong() * 4L
        if (expected > Int.MAX_VALUE) return false
        val decoded = ByteArray(expected.toInt())
        return try {
            inflater.setInput(compressed)
            var offset = 0
            while (offset < decoded.size) {
                val count = inflater.inflate(decoded, offset, decoded.size - offset)
                if (count == 0) {
                    if (inflater.needsDictionary() || inflater.needsInput() || inflater.finished()) break
                }
                offset += count
            }
            offset == decoded.size && applyRawRect(frame, frameWidth, frameHeight, x, y, width, height, decoded)
        } catch (_: Exception) {
            false
        }
    }

    private fun rectFits(frame: IntArray, fw: Int, fh: Int, x: Int, y: Int, w: Int, h: Int): Boolean =
        fw > 0 && fh > 0 && fw.toLong() * fh.toLong() == frame.size.toLong() &&
            x >= 0 && y >= 0 && w > 0 && h > 0 && x.toLong() + w <= fw && y.toLong() + h <= fh

    private fun clampU16(value: Int) = value.coerceIn(0, 65_535)
    private fun reverseBits(value: Byte): Byte {
        var input = value.toInt() and 0xff
        var output = 0
        repeat(8) { output = (output shl 1) or (input and 1); input = input shr 1 }
        return output.toByte()
    }
}
