package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogSingleFileSyncTest {
    @Test
    fun syncUsesTheRequiredDirtyDebounce() {
        assertEquals(3_000L, DiagnosticLogManager.PUBLIC_SYNC_INTERVAL_MILLIS)
    }

    @Test
    fun appendsLocallyAndOverwritesOnePublicEntry() {
        val directory = Files.createTempDirectory("diagnostic-session").toFile()
        try {
            val sink = RecordingSink()
            val session = DiagnosticLogSession(File(directory, "session.txt"), "session.txt", sink)

            assertTrue(session.appendLine("connected token=private-token"))
            assertTrue(session.appendLine("next event"))
            assertTrue(session.isDirty())
            assertEquals("connected token=[redacted]\nnext event\n", session.content())
            assertEquals(listOf("session.txt"), sink.created)

            val uri = session.flush()
            assertNotNull(uri)
            assertEquals(listOf(uri), sink.overwrittenUris)
            assertEquals(session.file.readText(), sink.contents.single())
            assertFalse(session.isDirty())

            session.appendLine("third event")
            assertEquals(uri, session.flush())
            assertEquals(listOf("session.txt"), sink.created)
            assertEquals(listOf(uri, uri), sink.overwrittenUris)
            assertTrue(sink.contents.last().endsWith("third event\n"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun refusesToExceedSessionLimit() {
        val directory = Files.createTempDirectory("diagnostic-limit").toFile()
        try {
            val session = DiagnosticLogSession(File(directory, "small.txt"), "small.txt", RecordingSink(), maxBytes = 5)
            assertTrue(session.appendLine("1234"))
            assertFalse(session.appendLine("x"))
            assertEquals("1234\n", session.file.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    private class RecordingSink : MediaStoreLogSink {
        val created = mutableListOf<String>()
        val overwrittenUris = mutableListOf<String>()
        val contents = mutableListOf<String>()

        override fun createEntry(filename: String, mimeType: String, relativePath: String): String {
            created += filename
            return "fake://downloads/$filename"
        }

        override fun overwriteEntry(uri: String, content: ByteArray) {
            overwrittenUris += uri
            contents += content.toString(Charsets.UTF_8)
        }
    }
}
