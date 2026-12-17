package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.nio.file.Files
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeTarExtractorTest {
    @Test fun extractsFilesModesAndSymlinksButRejectsTraversal() {
        val base = Files.createTempDirectory("safe-tar").toFile()
        val archive = File(base, "rootfs.tar.gz")
        val root = File(base, "root")
        val escaped = File(base.parentFile, "escape.txt")
        escaped.delete()
        try {
            GzipCompressorOutputStream(archive.outputStream()).use { gzip ->
                TarArchiveOutputStream(gzip).use { tar ->
                    addFile(tar, "usr/bin/tool", "#!/bin/sh\nexit 0\n".toByteArray(), 0b111_101_101)
                    val symlink = TarArchiveEntry("usr/bin/tool-link", TarArchiveEntry.LF_SYMLINK).apply { linkName = "tool" }
                    tar.putArchiveEntry(symlink); tar.closeArchiveEntry()
                    addFile(tar, "../../escape.txt", "bad".toByteArray(), 0b110_100_100)
                }
            }
            val result = SafeTarExtractor.extract(archive, root)
            assertTrue(File(root, "usr/bin/tool").isFile)
            assertTrue(File(root, "usr/bin/tool").canExecute())
            assertTrue(Files.isSymbolicLink(File(root, "usr/bin/tool-link").toPath()))
            assertTrue(result.rejectedEntries >= 1)
            assertFalse(escaped.exists())
            assertEquals("#!/bin/sh\nexit 0\n", File(root, "usr/bin/tool").readText())
        } finally { base.deleteRecursively(); escaped.delete() }
    }

    private fun addFile(tar: TarArchiveOutputStream, name: String, bytes: ByteArray, mode: Int) {
        val entry = TarArchiveEntry(name).apply { size = bytes.size.toLong(); this.mode = mode }
        tar.putArchiveEntry(entry); tar.write(bytes); tar.closeArchiveEntry()
    }
}
