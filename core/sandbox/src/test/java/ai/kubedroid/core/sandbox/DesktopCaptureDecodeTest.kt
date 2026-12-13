package ai.kubedroid.core.sandbox

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * P1.6 device contract: `shot.png read failed` — the guest rootfs is
 * invisible to the Android host, so the frame arrives as one line of
 * base64 stdout. This pins [decodeBase64Frame]: clean round-trip, and
 * null for the exact failure shapes seen on device (HTML SPA answers,
 * noise, truncation, non-PNG payloads).
 */
class DesktopCaptureDecodeTest {

    /** Minimal valid 1x1 transparent PNG (68 bytes, verified magic). */
    private val png1x1: ByteArray = java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR4nGNgAAIAAAUAAXpe" +
            "qz8AAAAASUVORK5CYII=",
    )

    @Test
    fun `clean base64 png round trips`() {
        val encoded = java.util.Base64.getEncoder().encodeToString(png1x1)
        val decoded = decodeBase64Frame(encoded)
        assertArrayEquals("single-line base64 must decode to the exact PNG", png1x1, decoded)
    }

    @Test
    fun `output with surrounding noise still decodes the frame line`() {
        val encoded = java.util.Base64.getEncoder().encodeToString(png1x1)
        val decoded = decodeBase64Frame("SHOUT_OK\n$encoded\n")
        assertArrayEquals(png1x1, decoded)
    }

    @Test
    fun `spa html answer is not a frame`() {
        assertNull(decodeBase64Frame("<!DOCTYPE html><html><body>opencode</body></html>"))
    }

    @Test
    fun `truncated base64 fails cleanly`() {
        val encoded = java.util.Base64.getEncoder().encodeToString(png1x1)
        assertNull(decodeBase64Frame(encoded.take(encoded.length / 2)))
    }

    @Test
    fun `valid base64 of non png bytes is rejected`() {
        val notPng = java.util.Base64.getEncoder()
            .encodeToString(ByteArray(128) { 'a'.code.toByte() })
        assertNull(decodeBase64Frame(notPng))
    }

    @Test
    fun `empty capture fails cleanly`() {
        assertNull(decodeBase64Frame(""))
        assertNull(decodeBase64Frame("   \n  "))
    }
}
