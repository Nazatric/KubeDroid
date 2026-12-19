package dev.nazatric.kubedroid.gui

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** Creates the standard 8-byte RFC 6143/TigerVNC password-file block. */
object RfbVncPasswdFileEncoder {
    private val passwordKey = byteArrayOf(0x17, 0x52, 0x6b, 0x06, 0x23, 0x4e, 0x58, 0x07)
        .map(::reverseBits)
        .toByteArray()

    fun encode(password: String): ByteArray {
        require(password.all { it.code in 0x20..0x7e }) { "VNC password must use printable ASCII" }
        val plainText = ByteArray(PASSWORD_BYTES)
        password.toByteArray(Charsets.US_ASCII).copyInto(plainText, endIndex = minOf(password.length, PASSWORD_BYTES))
        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(passwordKey, "DES"))
        return cipher.doFinal(plainText)
    }

    private fun reverseBits(value: Byte): Byte {
        var input = value.toInt() and 0xff
        var output = 0
        repeat(8) {
            output = (output shl 1) or (input and 1)
            input = input ushr 1
        }
        return output.toByte()
    }

    private const val PASSWORD_BYTES = 8
}
