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
    fun `opt in workspace bind is allowed only for the picked path`() {
        val paths = paths()
        val host = "/storage/emulated/0/Projects/demo"
        val guest = "/workspace/project"

        // Shroot: --bind-create HOST GUEST, jail stays silent for it.
        val sh = SandboxCommand.shroot(
            paths, listOf("sh", "-c", "true"), paths.shrootRuntimeDir(),
            optInBind = host to guest,
        )
        val bindAt = sh.args.indexOf("--bind-create")
        assertTrue("shroot must carry --bind-create", bindAt >= 0)
        assertEquals(host, sh.args[bindAt + 1])
        assertEquals(guest, sh.args[bindAt + 2])

        // PRoot: -b host:guest with the same opt-in.
        val pr = SandboxCommand.proot(
            paths, listOf("sh", "-c", "true"),
            optInBind = host to guest,
        )
        assertTrue(pr.args.contains("$host:$guest"))

        // Any OTHER host path still trips the jail even in opt-in mode.
        try {
            SandboxCommand.assertNoHostStorage(
                listOf("sh", "--bind", "/sdcard/Secrets"),
                allowedHostPaths = listOf(host),
            )
            fail("expected SandboxJailViolation for a different path")
        } catch (expected: SandboxJailViolation) {
            assertTrue(expected.message!!.contains("host storage"))
        }
    }

    @Test
    fun `resolv conf is written under filesDir with public resolvers`() {
        val paths = paths()
        val resolv = SandboxCommand.writeResolvConf(paths)
        assertTrue(resolv.absolutePath.startsWith(paths.root.absolutePath))
        assertTrue(resolv.readText().contains("nameserver 8.8.8.8"))
        assertTrue(resolv.readText().contains("nameserver 1.1.1.1"))
    }

    @Test
    fun `opencode serve carries auth env and jail-safe args`() {
        val cmd = SandboxCommand.opencodeServe(
            paths = paths(),
            engine = EngineChoice.PROOT,
            port = 4096,
            username = "opencode",
            password = "secret",
        )
        assertTrue(cmd.args.contains("serve"))
        assertTrue(cmd.args.contains("--hostname"))
        assertEquals("secret", cmd.environment["OPENCODE_SERVER_PASSWORD"])
        assertEquals("secret", cmd.environment["OPENCODE_PASSWORD"])
        assertEquals("opencode", cmd.environment["OPENCODE_SERVER_USERNAME"])
        SandboxCommand.assertNoHostStorage(cmd.args)
    }

    @Test
    fun `claude print builds stream-json flags inside the chosen engine`() {
        val cmd = SandboxCommand.claudePrint(
            paths = paths(),
            engine = EngineChoice.SHROOT,
            claudeArgs = listOf("--verbose", "--output-format", "stream-json"),
            extraEnv = mapOf("ANTHROPIC_API_KEY" to "k"),
        )
        assertTrue(cmd.args.contains("claude"))
        assertTrue(cmd.args.contains("-p"))
        assertTrue(cmd.args.contains("stream-json"))
        assertTrue(cmd.args.any { it.endsWith("shroot") || it.contains("shroot") })
        assertEquals("k", cmd.environment["ANTHROPIC_API_KEY"])
        SandboxCommand.assertNoHostStorage(cmd.args)
    }

    @Test
    fun `claude print always pins IS_SANDBOX=1 for the root guard`() {
        // Device report: as root the CLI refused bypassPermissions with
        // "--dangerously-skip-permissions cannot be used with root/sudo
        // privileges". The exact env value "1" is the switch that removes
        // the check (verified present in claude-linux-x64@2.1.345).
        val cmd = SandboxCommand.claudePrint(
            paths = paths(),
            engine = EngineChoice.SHROOT,
            claudeArgs = listOf("--permission-mode", "bypassPermissions"),
        )
        assertEquals("1", cmd.environment[SandboxCommand.IS_SANDBOX])

        // A caller-supplied value can never weaken the launch contract.
        val overridden = SandboxCommand.claudePrint(
            paths = paths(),
            engine = EngineChoice.SHROOT,
            claudeArgs = listOf("--verbose"),
            extraEnv = mapOf(SandboxCommand.IS_SANDBOX to "0"),
        )
        assertEquals("1", overridden.environment[SandboxCommand.IS_SANDBOX])
    }

    @Test
    fun `opencode serve forwards provider env into the guest`() {
        val cmd = SandboxCommand.opencodeServe(
            paths = paths(),
            engine = EngineChoice.PROOT,
            port = 4096,
            username = "opencode",
            password = "secret",
            extraEnv = mapOf("OPENAI_API_KEY" to "sk-x", "GEMINI_API_KEY" to "g-x"),
        )
        assertEquals("sk-x", cmd.environment["OPENAI_API_KEY"])
        assertEquals("g-x", cmd.environment["GEMINI_API_KEY"])
        assertEquals("secret", cmd.environment["OPENCODE_SERVER_PASSWORD"])
    }

    @Test
    fun `inEngine merges extra env without dropping engine env`() {
        val cmd = SandboxCommand.inEngine(
            paths = paths(),
            engine = EngineChoice.PROOT,
            command = listOf("sh"),
            extraEnv = mapOf("EXTRA_VALUE" to "1"),
        )
        assertEquals("1", cmd.environment["EXTRA_VALUE"])
        assertTrue(cmd.environment.containsKey("PROOT_LOADER"))
        assertTrue(cmd.environment.containsKey("LD_LIBRARY_PATH"))
    }
}
