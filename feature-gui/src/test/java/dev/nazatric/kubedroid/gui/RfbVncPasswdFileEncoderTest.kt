package dev.nazatric.kubedroid.gui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RfbVncPasswdFileEncoderTest {
    @Test fun encryptsAndTruncatesUsingTigerVncPasswordFormat() {
        assertArrayEquals(
            byteArrayOf(0xdb.toByte(), 0xd8.toByte(), 0x3c, 0xfd.toByte(), 0x72, 0x7a, 0x14, 0x58),
            RfbVncPasswdFileEncoder.encode("password"),
        )
        assertArrayEquals(RfbVncPasswdFileEncoder.encode("password"), RfbVncPasswdFileEncoder.encode("password-extra"))
        assertEquals(8, RfbVncPasswdFileEncoder.encode("abc").size)
    }

    @Test fun rejectsNonAsciiPasswords() {
        assertThrows(IllegalArgumentException::class.java) { RfbVncPasswdFileEncoder.encode("pässword") }
    }
}
