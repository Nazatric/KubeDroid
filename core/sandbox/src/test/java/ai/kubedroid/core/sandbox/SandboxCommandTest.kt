package ai.kubedroid.core.sandbox

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SandboxCommandTest {

    /** JVM-safe jail stand-in: a temp root instead of a device filesDir. */
    private fun paths(): SandboxPaths {
        val root = Files.createTempDirectory("kubedroid-sandbox-test").toFile()
        return SandboxPaths(
            root = root,
            rootfs = File(root, "rootfs"),
            downloads = File(root, "downloads"),
            shrootLibrary = File(root, "shroot-library"),
            runtimeLib = File(root, "runtime-lib"),
            tmp = File(root, "tmp"),
            nativeLibDir = Files.createTempDirectory("kubedroid-lib-test").toFile(),
        )
    }

    @Test
    fun `proot command wires loader env and never touches host storage`() {
        val paths = paths()
        val command = SandboxCommand.proot(paths, listOf("sh", "-c", "uname -a"))
        val joined = command.args.joinToString(" ")
        assertTrue(joined.contains(paths.proot.absolutePath))
        assertTrue(joined.contains(paths.prootLoader.absolutePath).not())
        assertEquals(paths.prootLoader.absolutePath, command.environment["PROOT_LOADER"])
        assertEquals(paths.runtimeLib.absolutePath, command.environment["LD_LIBRARY_PATH"])
        assertEquals("/root", command.environment["HOME"])
        assertTrue(joined.contains("-r ${paths.rootfs.absolutePath}"))
        assertFalse(joined.contains("/sdcard"))
        assertFalse(joined.contains("/storage/emulated"))
        assertTrue(joined.endsWith("-- sh -c uname -a"))
    }

    @Test
    fun `shroot command orders global options before exec`() {
        val paths = paths()
        val runtime = paths.nativeLibDir
        val command = SandboxCommand.shroot(paths, listOf("node", "--version"), runtime)
        val libraryIndex = command.args.indexOf("--library")
        val runtimeIndex = command.args.indexOf("--runtime")
        val execIndex = command.args.indexOf("exec")
        assertTrue(libraryIndex in 0 until execIndex)
        assertTrue(runtimeIndex in 0 until execIndex)
        assertEquals(SandboxCommand.ENV_NAME, command.args[execIndex + 1])
        assertTrue(command.args.containsAll(listOf("--", "node", "--version")))
        assertFalse(command.args.any { it.contains("/sdcard") })
    }

    @Test
    fun `busybox tar extract keeps archive and destination inside the jail`() {
        val paths = paths()
        val archive = File(paths.downloads, "rootfs.tar.gz")
        val command = SandboxCommand.busyboxTarExtract(paths, archive, paths.rootfs)
        assertEquals("tar", command.args[1])
        assertTrue(command.args.contains(archive.absolutePath))
        assertTrue(command.args.contains(paths.rootfs.absolutePath))
        assertTrue(command.args.contains(paths.busybox.absolutePath))
    }

    @Test
    fun `assertNoHostStorage rejects sdcard and storage bindings`() {
        val violations = listOf(
            listOf("proot", "-b", "/sdcard:/mnt/sdcard"),
            listOf("shroot", "--bind", "/storage/emulated/0:/host"),
            listOf("cp", "/mnt/sdcard/notes.txt", "/root/"),
            listOf("mount", "/mnt/media_rw/ABCD-1234:/usb"),
        )
        for (args in violations) {
            try {
                SandboxCommand.assertNoHostStorage(args)
                fail("expected SandboxJailViolation for $args")
            } catch (expected: SandboxJailViolation) {
                assertTrue(expected.message!!.contains("host storage"))
            }
        }
    }

    @Test
    fun `assertNoHostStorage accepts filesDir and system paths`() {
        SandboxCommand.assertNoHostStorage(
            listOf("sh", "-c", "ls /data/user/0/pkg/files/sandbox /dev /proc /sys"),
        )
    }

    @Test
    fun `resolv conf is written under filesDir with public resolvers`() {
        val paths = paths()
        val resolv = SandboxCommand.writeResolvConf(paths)
        assertTrue(resolv.absolutePath.startsWith(paths.root.absolutePath))
        assertTrue(resolv.readText().contains("nameserver 8.8.8.8"))
        assertTrue(resolv.readText().contains("nameserver 1.1.1.1"))
    }
}
