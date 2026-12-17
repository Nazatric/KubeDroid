package dev.nazatric.kubedroid.core.runtime

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksumVerifierTest {
    @Test fun acceptsMatchingSha256AndRejectsMismatchOrMalformedHash() {
        val bytes = "verified rootfs".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val file = Files.createTempFile("checksum", ".tar.gz").toFile()
        try {
            file.writeBytes(bytes)
            assertTrue(ChecksumVerifier.verify(file, hash))
            assertFalse(ChecksumVerifier.verify(file, "0".repeat(64)))
            assertFalse(ChecksumVerifier.verify(file, "not-a-checksum"))
            assertTrue(ChecksumVerifier.sha256(ByteArrayInputStream(bytes)).equals(hash, true))
        } finally { file.delete() }
    }
}
