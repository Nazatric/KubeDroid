package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxRuntimeScriptsSynchronizerTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun upgradesExistingUbuntuRootfsScriptsAtomicallyAndKeepsThemExecutable() {
        val rootfs = temporaryFolder.newFolder("old-ubuntu")
        File(rootfs, "etc").mkdirs()
        File(rootfs, "usr/local/bin").mkdirs()
        assertFalse(File(rootfs, "usr/local/bin/kubedroid-agent").exists())

        assertTrue(LinuxRuntimeScriptsSynchronizer.sync(rootfs, LinuxDistro.UBUNTU))

        val wrapper = File(rootfs, "usr/local/bin/kubedroid-agent")
        val setup = File(rootfs, "usr/local/bin/kubedroid-setup-tools")
        val bridge = File(rootfs, "usr/local/bin/kubedroid-mcp-stdio")
        val gui = File(rootfs, "usr/local/bin/kubedroid-gui")
        val profile = File(rootfs, "etc/profile.d/kubedroid.sh")
        listOf(wrapper, setup, bridge, gui, profile).forEach { file ->
            assertTrue("${file.name} should be present", file.isFile)
            assertTrue("${file.name} should not be empty", file.length() > 0)
            assertTrue("${file.name} should be executable", file.canExecute())
        }
        assertTrue(wrapper.readText().contains("/tmp/kubedroid-agent-install.lock"))
        assertTrue(wrapper.readText().contains("Installing %s..."))
        assertTrue(wrapper.readText().contains("run_npm()"))
        assertTrue(wrapper.readText().contains("export DISPLAY=:1"))
        assertTrue(wrapper.readText().contains("export NODE_OPTIONS=--dns-result-order=ipv4first"))
        assertTrue(wrapper.readText().contains("--no-fund --no-audit --progress=true"))
        assertTrue(wrapper.readText().contains("node /usr/local/lib/node_modules/npm/bin/npm-cli.js"))
        assertTrue(wrapper.readText().contains("chmod 0755 \"/usr/local/bin/${'$'}binary\""))
        assertTrue(bridge.readText().contains("KUBEDROID_MCP_TOKEN"))
        assert0755(gui)
        assertTrue(gui.readText().contains("-localhost -rfbport"))
        assertTrue(gui.readText().contains("KUBEDROID_VNC_PASS"))
        assertFalse(gui.readText().contains("0.0.0.0"))
        assertTrue(setup.readText().contains("python3-minimal"))
        assertTrue(setup.readText().contains("Unpacking Node.js..."))
        assertTrue(setup.readText().contains("--no-same-owner"))
        assertTrue(setup.readText().contains("chmod 0755 /usr/local/bin/node /usr/local/bin/npm /usr/local/bin/npx"))
        assertTrue(setup.readText().contains("npm-cli.js -v"))
        assertTrue(setup.readText().contains("Done! Node ${'$'}(node -v) & git are ready."))
        assertTrue(setup.readText().contains("latest-v22.x"))
        assertTrue(setup.readText().contains("linux-arm64"))
        assertTrue(profile.readText().contains("export HOME=/workspace"))
        assertTrue(profile.readText().contains("export DISPLAY=:1"))
        assertTrue(rootfs.walkTopDown().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun syncsWorkspaceAgentScriptsWithUnixLineEndings() {
        val workspace = temporaryFolder.newFolder("workspace")
        assertTrue(LinuxRuntimeScriptsSynchronizer.syncWorkspace(workspace, LinuxDistro.ALPINE))
        val wrapper = File(workspace, ".kubedroid/bin/kubedroid-agent")
        val setup = File(workspace, ".kubedroid/bin/kubedroid-setup-tools")
        val bridge = File(workspace, ".kubedroid/bin/kubedroid-mcp-stdio")
        val gui = File(workspace, ".kubedroid/bin/kubedroid-gui")
        assertTrue(wrapper.isFile && setup.isFile && bridge.isFile && gui.isFile)
        assertTrue(gui.canExecute())
        assert0755(gui)
        listOf(wrapper, setup, bridge, gui).forEach { file ->
            val text = file.readText()
            val expectedShebang = if (file == bridge) "#!/usr/bin/env python3\n" else "#!/bin/sh\n"
            assertTrue(text.startsWith(expectedShebang))
            assertFalse(text.contains("\r"))
        }
        assertTrue(wrapper.readText().contains("kill -0"))
        assertTrue(bridge.readText().contains("KUBEDROID_MCP_TOKEN"))
    }

    private fun assert0755(file: File) {
        assertEquals(
            setOf(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_EXECUTE,
            ),
            Files.getPosixFilePermissions(file.toPath()),
        )
    }

    @Test
    fun missingRootfsDoesNotCreateDirectories() {
        val rootfs = File(temporaryFolder.root, "not-installed")
        assertFalse(LinuxRuntimeScriptsSynchronizer.sync(rootfs, LinuxDistro.UBUNTU))
        assertFalse(rootfs.exists())
    }
}
