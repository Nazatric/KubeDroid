package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

object ChecksumVerifier {
    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count > 0) digest.update(buffer, 0, count)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun verify(file: File, expected: String): Boolean {
        if (!expected.matches(Regex("[a-fA-F0-9]{64}"))) return false
        return file.inputStream().buffered().use { sha256(it).equals(expected, ignoreCase = true) }
    }
}
