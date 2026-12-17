package dev.nazatric.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PtyLaunchSpecTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun defaultSpecUsesCleanLocalShellEnvironmentAndCreatesWorkspace() {
        val spec = PtyLaunchSpec.localWorkspace(temporaryFolder.root)
        assertEquals("/system/bin/sh", spec.executable)
        assertEquals(listOf("-i"), spec.args)
        assertTrue(spec.workingDir.endsWith("/workspace"))
        assertTrue(java.io.File(spec.workingDir).isDirectory)
        assertEquals("xterm-256color", spec.environment["TERM"])
        assertEquals("truecolor", spec.environment["COLORTERM"])
        assertEquals(spec.workingDir, spec.environment["HOME"])
        assertEquals(spec.workingDir, spec.environment["PWD"])
        assertEquals("\$ ", spec.environment["PS1"])
        val shellRc = java.io.File(requireNotNull(spec.environment["ENV"]))
        assertTrue(shellRc.readText().contains("PS1='\$ '"))
        assertEquals("/system/bin/sh", spec.argumentVector().first())
    }

    @Test
    fun localShellCanStartInPersistentActiveProject() {
        val project = temporaryFolder.newFolder("project")
        val spec = PtyLaunchSpec.localWorkspace(temporaryFolder.root, workingDirectory = project)
        assertEquals(project.absolutePath, spec.workingDir)
        assertEquals(project.absolutePath, spec.environment["PWD"])
        assertEquals(project.absolutePath, spec.environment["HOME"])
    }

    @Test
    fun customEnvironmentOverridesPrepareLaunchSpecForAnotherRuntime() {
        val spec = PtyLaunchSpec.localWorkspace(
            temporaryFolder.root,
            environmentOverrides = mapOf("TERM" to "xterm", "ROOTFS" to "/data/local/linux"),
        )
        assertEquals("xterm", spec.environment["TERM"])
        assertEquals("/data/local/linux", spec.environment["ROOTFS"])
        assertTrue(spec.environmentVector().contains("TERM=xterm"))
    }
}
