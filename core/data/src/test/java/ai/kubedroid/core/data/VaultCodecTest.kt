package ai.kubedroid.core.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VaultCodecTest {

    @Test
    fun `roundtrip preserves nonce and ciphertext bytes`() {
        val nonce = ByteArray(12) { it.toByte() }
        val ciphertext = ByteArray(48) { (it * 3).toByte() }
        val stored = VaultCodec.encode(nonce, ciphertext)
        val decoded = VaultCodec.decode(stored)
        requireNotNull(decoded)
        assertArrayEquals(nonce, decoded.first)
        assertArrayEquals(ciphertext, decoded.second)
    }

    @Test
    fun `encode uses versioned url-safe base64 framing`() {
        val stored = VaultCodec.encode(ByteArray(12) { 0 }, byteArrayOf(-1, -2, -3))
        assertEquals("v1", stored.substringBefore(":"))
        // URL-safe alphabet: no '+' or '/' even for bytes that would produce them.
        val payload = stored.substringAfter(":")
        assertEquals(false, payload.contains('+') || payload.contains('/') || payload.contains('='))
    }

    @Test
    fun `decode rejects foreign framing`() {
        assertNull(VaultCodec.decode("v2:AAAA:BBBB"))
        assertNull(VaultCodec.decode("plaintext"))
        assertNull(VaultCodec.decode("v1:only-one-colon"))
        assertNull(VaultCodec.decode("v1::"))
    }

    @Test
    fun `decode rejects invalid base64`() {
        assertNull(VaultCodec.decode("v1:!!!not-base64!!!:AAAA"))
    }
}
