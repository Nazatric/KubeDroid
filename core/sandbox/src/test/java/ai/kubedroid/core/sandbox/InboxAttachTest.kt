package ai.kubedroid.core.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxAttachTest {

    @Test
    fun `sanitize keeps plain names intact`() {
        assertEquals("report.pdf", InboxAttach.sanitize("report.pdf"))
        assertEquals("my_file-2.apk", InboxAttach.sanitize("my_file-2.apk"))
    }

    @Test
    fun `sanitize drops path components`() {
        assertEquals("passwd", InboxAttach.sanitize("../../etc/passwd"))
        assertEquals("photo.jpg", InboxAttach.sanitize("/storage/emulated/0/photo.jpg"))
        assertEquals("a.txt", InboxAttach.sanitize("C:\\Users\\a.txt"))
    }

    @Test
    fun `sanitize neutralizes shell metacharacters`() {
        val name = InboxAttach.sanitize("x'; rm -rf / #.apk")
        assertTrue(name, name.matches(Regex("[A-Za-z0-9._-]+")))
        assertFalse(name.contains('\''))
        assertFalse(name.contains(';'))
        assertFalse(name.contains(' '))
    }

    @Test
    fun `sanitize rejects dot-only and empty names`() {
        assertEquals("attach", InboxAttach.sanitize(".."))
        assertEquals("attach", InboxAttach.sanitize("."))
        assertEquals("attach", InboxAttach.sanitize(""))
        assertEquals("attach", InboxAttach.sanitize("/"))
    }

    @Test
    fun `sanitize caps long names`() {
        val raw = "a".repeat(300) + ".apk"
        assertEquals(96, InboxAttach.sanitize(raw).length)
    }

    @Test
    fun `unique path script targets the inbox and prints the winner`() {
        val script = InboxAttach.uniquePathScript("app.apk")
        assertTrue(script, script.startsWith("d=/workspace/inbox;"))
        assertTrue(script, script.contains("mkdir -p"))
        assertTrue(script, script.contains("n='app.apk'"))
        assertTrue(script, script.contains("while [ -e"))
        assertTrue(script, script.contains("printf '%s\\n'"))
    }

    @Test
    fun `unique path script quotes a sanitized name only`() {
        val script = InboxAttach.uniquePathScript("evil'.apk")
        // The raw name's quote must be gone; only the sanitized form is
        // embedded between the script's own single quotes.
        assertFalse(script, script.contains("evil'"))
        assertTrue(script, script.contains("n='evil_.apk'"))
    }

    @Test
    fun `chunking is lossless and respects the cap`() {
        val payload = "QUJD".repeat(9_000) // 36k chars > one chunk
        val chunks = InboxAttach.chunkB64(payload)
        assertTrue(chunks.size > 1)
        chunks.forEach { assertTrue(it.length <= InboxAttach.CHUNK_B64) }
        assertEquals(payload, chunks.joinToString(""))
    }

    @Test
    fun `chunking an empty payload yields no writes`() {
        assertEquals(emptyList<String>(), InboxAttach.chunkB64(""))
    }
}
