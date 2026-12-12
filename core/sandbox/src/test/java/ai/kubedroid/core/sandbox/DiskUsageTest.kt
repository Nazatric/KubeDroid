package ai.kubedroid.core.sandbox

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class DiskUsageTest {

    private fun tempTree(): File = Files.createTempDirectory("disk-usage").toFile()

    @Test
    fun `sparse files count allocated blocks not logical length`() {
        val root = tempTree()
        val sparse = File(root, "sparse")
        // Logical 1 GiB, physically ~0 allocated (sparse file) — the device
        // bug reported the full length (105 GB breakdown on a 36 GB device).
        java.io.RandomAccessFile(sparse, "rw").use { it.setLength(1L shl 30) }
        assertEquals(1L shl 30, sparse.length())
        val stat = mapOf(
            sparse.name to DiskUsage.Stat(dev = 1, ino = 7, blocks = 8, isDirectory = false, isSymbolicLink = false),
            root.name to DiskUsage.Stat(dev = 1, ino = 1, blocks = 2, isDirectory = true, isSymbolicLink = false),
        )
        val total = DiskUsage.allocatedBytes(root) { f -> stat[f.name] }
        // 8 blocks * 512 + root dir 2 * 512 — never the 1 GiB logical size.
        assertEquals(8 * 512L + 2 * 512L, total)
    }

    @Test
    fun `hardlinks to the same inode are counted once`() {
        val root = tempTree()
        File(root, "a").writeBytes(ByteArray(4))
        File(root, "b").writeBytes(ByteArray(4))
        val stat = mapOf(
            "a" to DiskUsage.Stat(dev = 9, ino = 42, blocks = 8, isDirectory = false, isSymbolicLink = false),
            "b" to DiskUsage.Stat(dev = 9, ino = 42, blocks = 8, isDirectory = false, isSymbolicLink = false),
            root.name to DiskUsage.Stat(dev = 9, ino = 1, blocks = 1, isDirectory = true, isSymbolicLink = false),
        )
        val total = DiskUsage.allocatedBytes(root) { f -> stat[f.name] }
        // One (dev, ino) pair contributes 8 blocks once + the dir itself.
        assertEquals(8 * 512L + 512L, total)
    }

    @Test
    fun `symlinks are skipped and never followed`() {
        val root = tempTree()
        val outside = File(root, "real").apply { writeBytes(ByteArray(16)) }
        val link = File(root, "link")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        val stat = { f: File ->
            when (f.name) {
                "link" -> DiskUsage.Stat(dev = 1, ino = 99, blocks = 0, isDirectory = false, isSymbolicLink = true)
                "real" -> DiskUsage.Stat(dev = 1, ino = 10, blocks = 4, isDirectory = false, isSymbolicLink = false)
                else -> DiskUsage.Stat(dev = 1, ino = 1, blocks = 1, isDirectory = true, isSymbolicLink = false)
            }
        }
        val total = DiskUsage.allocatedBytes(root, stat)
        // real counted once (4 blocks); the symlink contributes nothing.
        assertEquals(4 * 512L + 512L, total)
    }

    @Test
    fun `jvm fallback uses file length when the stat probe is unavailable`() {
        val root = tempTree()
        File(root, "plain").writeBytes(ByteArray(5))
        val total = DiskUsage.allocatedBytes(root) { null }
        assertEquals(5L, total)
    }
}
