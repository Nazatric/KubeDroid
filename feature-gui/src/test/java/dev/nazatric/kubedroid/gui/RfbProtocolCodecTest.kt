package dev.nazatric.kubedroid.gui

import java.util.zip.Deflater
import java.util.zip.Inflater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RfbProtocolCodecTest {
    @Test fun negotiatesSupportedServerVersions() {
        assertEquals("RFB 003.008\n", RfbProtocolCodec.negotiateProtocolVersion("RFB 003.008\n"))
        assertEquals("RFB 003.008\n", RfbProtocolCodec.negotiateProtocolVersion("RFB 003.889\n"))
        assertEquals("RFB 003.007\n", RfbProtocolCodec.negotiateProtocolVersion("RFB 003.007\n"))
        assertEquals("RFB 003.003\n", RfbProtocolCodec.negotiateProtocolVersion("RFB 003.006\n"))
    }

    @Test fun encryptsKnownVncChallengeWithReversedDesKeyBits() {
        val challenge = ByteArray(16) { it.toByte() }
        val expected = byteArrayOf(0xb8.toByte(), 0x66, 0x92.toByte(), 0x41, 0x25, 0xc8.toByte(), 0xee.toByte(), 0xbb.toByte(), 0x9d.toByte(), 0xeb.toByte(), 0xc1.toByte(), 0xdb.toByte(), 0x61, 0xc5.toByte(), 0x38, 0xe2.toByte())
        assertArrayEquals(expected, RfbProtocolCodec.vncAuthEncryptChallenge("password", challenge))
    }

    @Test fun encodesPixelFormatAndInputPackets() {
        assertArrayEquals(byteArrayOf(0, 0, 0, 0, 32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0), RfbProtocolCodec.encodeSetPixelFormat32BppRgbx())
        val pointer = RfbProtocolCodec.encodePointerEvent(1, -5, 70_000)
        assertEquals(5, pointer[0].toInt())
        assertEquals(0, pointer[2].toInt())
        assertEquals(0, pointer[3].toInt())
        assertEquals(0xff, pointer[4].toInt() and 0xff)
        assertEquals(0xff, pointer[5].toInt() and 0xff)
        assertArrayEquals(byteArrayOf(4, 1, 0, 0, 0, 0, -1, 13), RfbProtocolCodec.encodeKeyEvent(true, 0xff0d))
        val encodings = RfbProtocolCodec.encodeSetEncodings(intArrayOf(RfbProtocolCodec.RAW, RfbProtocolCodec.COPY_RECT, RfbProtocolCodec.ZLIB, RfbProtocolCodec.DESKTOP_SIZE))
        assertEquals(20, encodings.size)
        assertEquals(4, ((encodings[2].toInt() and 0xff) shl 8) or (encodings[3].toInt() and 0xff))
        assertEquals(3, RfbProtocolCodec.encodeFramebufferUpdateRequest(true, 0, 0, 10, 20)[0].toInt())
        assertEquals(0xff0d, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Enter"))
        assertEquals(0xff08, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Backspace"))
        assertEquals(0xff09, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Tab"))
        assertEquals(0xff1b, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Escape"))
        assertEquals(0xff51, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Left"))
        assertEquals(0xff52, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Up"))
        assertEquals(0xff53, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Right"))
        assertEquals(0xff54, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Down"))
        assertEquals(0xffff, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Delete"))
        assertEquals(0xff50, RfbProtocolCodec.charAndKeyToX11Keysym(null, "Home"))
        assertEquals(0xff57, RfbProtocolCodec.charAndKeyToX11Keysym(null, "End"))
        assertEquals(1, RfbProtocolCodec.charAndKeyToX11Keysym('a', ctrl = true))
        assertEquals('x'.code, RfbProtocolCodec.charAndKeyToX11Keysym('x'))
    }

    @Test fun appliesRawAndCopyRectWithoutCorruptingOverlappingSource() {
        val frame = IntArray(4)
        val raw = byteArrayOf(0x33, 0x22, 0x11, 0, 0x66, 0x55, 0x44, 0)
        assertTrue(RfbProtocolCodec.applyRawRect(frame, 2, 2, 0, 0, 2, 1, raw))
        assertEquals(0xff112233.toInt(), frame[0])
        assertEquals(0xff445566.toInt(), frame[1])
        assertTrue(RfbProtocolCodec.applyCopyRect(frame, 2, 2, 0, 1, 2, 1, 0, 0))
        assertEquals(frame[0], frame[2])
        assertEquals(frame[1], frame[3])
    }

    @Test fun decodesZlibAndRejectsMalformedRectangles() {
        val pixels = byteArrayOf(1, 2, 3, 0)
        val deflater = Deflater().apply { setInput(pixels); finish() }
        val compressed = ByteArray(32)
        val length = deflater.deflate(compressed)
        deflater.end()
        val frame = IntArray(1)
        assertTrue(RfbProtocolCodec.applyZlibRect(frame, 1, 1, 0, 0, 1, 1, compressed.copyOf(length), Inflater()))
        assertEquals(0xff030201.toInt(), frame[0])
        assertFalse(RfbProtocolCodec.applyRawRect(frame, 1, 1, 1, 0, 1, 1, pixels))
        assertFalse(RfbProtocolCodec.applyRawRect(frame, 1, 1, 0, 0, 1, 1, byteArrayOf(1)))
        assertFalse(RfbProtocolCodec.applyCopyRect(frame, 1, 1, 0, 0, 1, 1, 1, 0))
    }
}
