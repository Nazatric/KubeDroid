package ai.kubedroid.core.sandbox

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M6 regression suite for the Agents/Skill/Self-test shell steps. The
 * device blocker (hardcoded `package/bin` extraction) and the Skill stage's nested
 * npm layout are exactly the kind of path assumptions these tests pin
 * down — every archive layout the pinned assets have been observed with.
 */
class BootstrapScriptsTest {

    // ------------------------------------------------------- layout resolver

    @Test
    fun `resolves github release layout - binary at archive root`() {
        val dir = "/tmp/tmp.abc"
        val resolved = BootstrapScripts.resolveExecutable(
            dir = dir,
            name = "opencode",
            candidates = listOf("$dir/opencode"),
        )
        assertEquals("$dir/opencode", resolved)
    }

    @Test
    fun `resolves nested bin layout`() {
        val dir = "/tmp/tmp.abc"
        val resolved = BootstrapScripts.resolveExecutable(
            dir = dir,
            name = "opencode",
            candidates = listOf("$dir/README.md", "$dir/bin/opencode"),
        )
        assertEquals("$dir/bin/opencode", resolved)
    }

    @Test
    fun `resolves npm package bin layout`() {
        val dir = "/tmp/tmp.abc"
        val resolved = BootstrapScripts.resolveExecutable(
            dir = dir,
            name = "opencode",
            candidates = listOf("$dir/package/bin/opencode"),
        )
        assertEquals("$dir/package/bin/opencode", resolved)
    }

    @Test
    fun `npm layout wins over root when both exist`() {
        val dir = "/tmp/tmp.abc"
        val resolved = BootstrapScripts.resolveExecutable(
            dir = dir,
            name = "opencode",
            candidates = listOf("$dir/opencode", "$dir/package/bin/opencode"),
        )
        assertEquals("$dir/package/bin/opencode", resolved)
    }

    @Test
    fun `missing binary resolves to null for the diagnostic path`() {
        val dir = "/tmp/tmp.abc"
        assertNull(
            BootstrapScripts.resolveExecutable(
                dir = dir,
                name = "opencode",
                candidates = listOf("$dir/README.md", "$dir/package/bin/other"),
            ),
        )
        assertNull(BootstrapScripts.resolveExecutable(dir, "opencode", emptyList()))
    }

    @Test
    fun `candidates are matched by exact file name only`() {
        val dir = "/tmp/tmp.abc"
        assertNull(
            BootstrapScripts.resolveExecutable(
                dir = dir,
                name = "opencode",
                candidates = listOf("$dir/opencode-backup", "$dir/myopencode"),
            ),
        )
    }

    @Test
    fun `shq single-quotes embedded quotes safely`() {
        assertEquals("'plain'", BootstrapScripts.shq("plain"))
        assertEquals("'it'\\''s'", BootstrapScripts.shq("it's"))
    }

    // ------------------------------------------------------- script contracts

    @Test
    fun `extract script finds candidates dynamically and marks the temp dir`() {
        val script = BootstrapScripts.extractCandidatesScript("opencode")
        assertTrue(script.startsWith("set -e;"))
        assertTrue("mktemp" in script)
        assertTrue("DIR=" in script)
        assertTrue("tar -xzf -" in script)
        assertTrue("find" in script && "-type f -name opencode" in script)
        assertFalse("package/bin" in script)
    }

    @Test
    fun `install script uses install -m 0755, cleans up and verifies`() {
        val script = BootstrapScripts.installExecutableScript(
            dir = "/tmp/tmp.abc",
            binary = "/tmp/tmp.abc/opencode",
            target = "/usr/local/bin/opencode",
            verifyCommand = "opencode --version",
        )
        assertTrue("install -m 0755" in script)
        assertTrue("'/tmp/tmp.abc/opencode'" in script)
        assertTrue("'/usr/local/bin/opencode'" in script)
        assertTrue("rm -rf '/tmp/tmp.abc'" in script)
        assertTrue("opencode --version && echo INSTALL_OK" in script)
        assertTrue(script.startsWith("set -e;"))
    }

    @Test
    fun `listing script dumps the archive and removes it`() {
        val script = BootstrapScripts.listArchiveScript("/tmp/tmp.abc")
        assertEquals("ls -laR '/tmp/tmp.abc'; rm -rf '/tmp/tmp.abc'", script)
    }

    @Test
    fun `raw binary install writes once, chmods and verifies`() {
        val script = BootstrapScripts.rawBinaryInstallScript(
            target = "/usr/local/bin/claude",
            verifyCommand = "claude --version",
        )
        assertTrue("cat > '/usr/local/bin/claude'" in script)
        assertTrue("chmod 755 '/usr/local/bin/claude'" in script)
        assertTrue("claude --version && echo INSTALL_OK" in script)
        assertFalse("tar " in script)
    }

    // ----------------------------------------------------------- gzip sniff

    @Test
    fun `looksGzip detects the gzip magic and rejects raw ELF`() {
        val gzip = File.createTempFile("gzip", ".bin").apply {
            deleteOnExit()
            writeBytes(byteArrayOf(0x1f.toByte(), 0x8b.toByte(), 0x08, 0x00))
        }
        val elf = File.createTempFile("elf", ".bin").apply {
            deleteOnExit()
            writeBytes(byteArrayOf(0x7f, 0x45, 0x4c, 0x46, 0x02, 0x01))
        }
        val empty = File.createTempFile("empty", ".bin").apply { deleteOnExit() }
        assertTrue(BootstrapScripts.looksGzip(gzip))
        assertFalse(BootstrapScripts.looksGzip(elf))
        assertFalse(BootstrapScripts.looksGzip(empty))
    }

    // ------------------------------------------------------------ skill stage

    @Test
    fun `skill script locates the skill file dynamically and links all three agent paths`() {
        val script = BootstrapScripts.skillScript()
        // Dynamic location — never a hardcoded package/… path (the npm
        // tarball nests the skill under skills/unslop-anything/).
        assertTrue("npm pack unslop-anything@${SandboxAssets.UNSLOP_VERSION}" in script)
        assertTrue("-name SKILL.md -print -quit" in script)
        assertTrue("dirname" in script)
        assertFalse("--strip-components" in script)
        // All three symlinks from the M6 contract.
        assertTrue("/root/.agents/skills/unslop-anything" in script)
        assertTrue("/root/.claude/skills/unslop-anything" in script)
        assertTrue("/root/.config/opencode/skills/unslop-anything" in script)
        // Shared dir + marker + loud failure when the layout shifts again.
        assertTrue(SandboxAssets.SKILL_DIR in script)
        assertTrue("echo SKILL_OK" in script)
        assertTrue("SKILL.md missing from unslop-anything tarball" in script)
        assertEquals(3, Regex("ln -sfn").findAll(script).count())
        assertEquals(
            3,
            Regex("test -f /root/\\.(agents|claude|config)\\S*/skills/unslop-anything/SKILL.md")
                .findAll(script)
                .count(),
        )
    }

    // ----------------------------------------------------------- self-test

    @Test
    fun `selftest covers runtimes, host MCP probe and bounded serve probe`() {
        val script = BootstrapScripts.selftestScript()
        // Runtimes + agent CLIs.
        for (check in listOf(
            "node --version", "python3 --version", "rg --version", "jq --version",
            "opencode --version", "claude --version", "command -v scrot",
            "command -v zstd", "command -v curl",
        )) {
            assertTrue("missing check: $check", check in script)
        }
        // Skill links + display.
        assertTrue(SandboxAssets.SKILL_RELATIVE_PATH in script)
        assertTrue("/root/.agents/skills/unslop-anything/SKILL.md" in script)
        assertTrue("/root/.config/opencode/skills/unslop-anything/SKILL.md" in script)
        assertTrue("test -S /tmp/.X11-unix/X1" in script)
        // Host MCP loopback probe.
        assertTrue("http://127.0.0.1:8787/mcp" in script)
        assertTrue("--max-time 5" in script)
        assertTrue("'Content-Type: application/json'" in script)
        // opencode serve probe: explicit port flags (verified against the
        // upstream `opencode serve --help` fixture), per-run port, bounded
        // polling, guaranteed kill — never a hang.
        assertTrue("opencode serve --hostname 127.0.0.1 --port" in script)
        assertTrue("4200 + (\$\$ % 700)" in script)
        assertTrue("[ \"\$i\" -lt 20 ]" in script)
        assertTrue("--max-time 2" in script)
        assertTrue("kill \"\$ocpid\"" in script)
        assertTrue("wait \"\$ocpid\"" in script)
        assertTrue("echo SELFTEST_OK" in script)
        assertFalse("package/bin" in script)
    }
}
