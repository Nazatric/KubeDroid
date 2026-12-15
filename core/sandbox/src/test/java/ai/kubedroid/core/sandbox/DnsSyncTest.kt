package ai.kubedroid.core.sandbox

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device gate — Android DNS sync: the device's nameservers must land
 * in BOTH resolver files the engines read (PRoot bind source + shroot
 * guest /etc/resolv.conf), with a sane fallback and validation.
 */
class DnsSyncTest {

    private fun paths(): SandboxPaths {
        val tmp = Files.createTempDirectory("kubedroid-dns").toFile()
        val root = File(tmp, "sandbox")
        return SandboxPaths(
            root = root,
            rootfs = File(root, "rootfs"),
            downloads = File(root, "downloads"),
            shrootLibrary = File(root, "shroot-library"),
            runtimeLib = File(root, "runtime-lib"),
            tmp = File(root, "tmp"),
            nativeLibDir = tmp,
        )
    }

    @Test
    fun `normalize keeps valid unique servers and drops garbage`() {
        val list = DnsSync.normalize(
            listOf("9.9.9.9", " 9.9.9.9 ", "not-an-ip", "", "8.8.4.4", "511.1.1.1"),
        )
        assertEquals(listOf("9.9.9.9", "8.8.4.4"), list)
    }

    @Test
    fun `normalize falls back when nothing valid remains`() {
        assertEquals(DnsSync.FALLBACK, DnsSync.normalize(listOf("", "junk")))
        assertEquals(DnsSync.FALLBACK, DnsSync.normalize(emptyList()))
    }

    @Test
    fun `write fills pr bound source and shroot guest resolv conf`() {
        val paths = paths()
        val applied = DnsSync.write(paths, listOf("9.9.9.9", "bad", "8.8.8.8"))
        assertEquals(listOf("9.9.9.9", "8.8.8.8"), applied)

        val prSource = File(paths.root, "etc/resolv.conf")
        val guest = File(paths.rootfs, "etc/resolv.conf")
        assertTrue("prone bind source written", prSource.isFile)
        assertTrue("shroot guest resolv written", guest.isFile)
        val text = prSource.readText()
        assertEquals("nameserver 9.9.9.9\nnameserver 8.8.8.8\n", text)
        assertEquals(text, guest.readText())
    }

    @Test
    fun `resolv conf body lists each nameserver`() {
        assertEquals(
            "nameserver 1.1.1.1\nnameserver 8.8.8.8\n",
            DnsSync.resolvConf(listOf("1.1.1.1", "8.8.8.8")),
        )
    }

    @Test
    fun `shroot commands carry the current device dns flags`() {
        val paths = paths()
        SandboxCommand.dnsServers = listOf("9.9.9.9")
        try {
            val cmd = SandboxCommand.shroot(
                paths = paths,
                command = listOf("true"),
                runtimeDir = paths.nativeLibDir,
            )
            val args = cmd.args
            val idx = args.indexOf("--dns")
            assertTrue("shroot must pass --dns", idx >= 0)
            assertEquals("9.9.9.9", args.getOrNull(idx + 1))
        } finally {
            SandboxCommand.dnsServers = DnsSync.FALLBACK
        }
    }
}
