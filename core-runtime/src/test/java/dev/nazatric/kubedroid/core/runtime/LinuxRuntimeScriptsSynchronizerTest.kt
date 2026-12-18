package dev.nazatric.kubedroid.core.runtime

import java.io.File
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
        val profile = File(rootfs, "etc/profile.d/kubedroid.sh")
        listOf(wrapper, setup, profile).forEach { file ->
            assertTrue("${file.name} should be present", file.isFile)
            assertTrue("${file.name} should not be empty", file.length() > 0)
            assertTrue("${file.name} should be executable", file.canExecute())
        }
        assertTrue(wrapper.readText().contains("/tmp/kubedroid-agent-install.lock"))
        assertTrue(wrapper.readText().contains("Installing %s..."))
        assertTrue(setup.readText().contains("python3-minimal"))
        assertTrue(setup.readText().contains("latest-v22.x"))
        assertTrue(setup.readText().contains("linux-arm64"))
        assertTrue(profile.readText().contains("export HOME=/workspace"))
        assertTrue(rootfs.walkTopDown().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun syncsWorkspaceAgentScriptsWithUnixLineEndings() {
        val workspace = temporaryFolder.newFolder("workspace")
        assertTrue(LinuxRuntimeScriptsSynchronizer.syncWorkspace(workspace, LinuxDistro.ALPINE))
        val wrapper = File(workspace, ".kubedroid/bin/kubedroid-agent")
        val setup = File(workspace, ".kubedroid/bin/kubedroid-setup-tools")
        assertTrue(wrapper.isFile && setup.isFile)
        listOf(wrapper, setup).forEach { file ->
            val text = file.readText()
            assertTrue(text.startsWith("#!/bin/sh\n"))
            assertFalse(text.contains("\r"))
        }
        assertTrue(wrapper.readText().contains("kill -0"))
    }

    @Test
    fun missingRootfsDoesNotCreateDirectories() {
        val rootfs = File(temporaryFolder.root, "not-installed")
        assertFalse(LinuxRuntimeScriptsSynchronizer.sync(rootfs, LinuxDistro.UBUNTU))
        assertFalse(rootfs.exists())
    }
}
