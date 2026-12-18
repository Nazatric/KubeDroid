package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxRuntimeScriptsSyntaxTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun generatedShellScriptsParseCleanlyForUbuntuAndAlpine() {
        val shellScripts = mutableListOf<Pair<String, String>>()
        LinuxDistro.entries.forEach { distro ->
            shellScripts += "${distro.name.lowercase()}-setup-tools" to LinuxSetupScripts.setupToolsScript(distro)
        }
        shellScripts += "agent" to LinuxSetupScripts.agentWrapperScript()
        LinuxDistro.entries.forEach { distro ->
            shellScripts += "${distro.name.lowercase()}-gui" to LinuxSetupScripts.guiScript(distro)
        }

        shellScripts.forEach { (name, contents) ->
            val script = File(temporaryFolder.root, name)
            script.writeText(contents, StandardCharsets.UTF_8)
            assertShellParses("sh", script)
            if (hasBash()) assertShellParses("bash", script)
        }

        val workspace = temporaryFolder.newFolder("mcp-workspace")
        assertTrue(LinuxRuntimeScriptsSynchronizer.syncWorkspace(workspace, LinuxDistro.UBUNTU))
        val bridge = File(workspace, ".kubedroid/bin/kubedroid-mcp-stdio")
        if (hasPython()) assertCommand("python3", "-m", "py_compile", bridge.absolutePath)
    }

    @Test fun generatedScriptsKeepSetupProgressAndAgentEnvironment() {
        val ubuntu = LinuxSetupScripts.setupToolsScript(LinuxDistro.UBUNTU)
        val alpine = LinuxSetupScripts.setupToolsScript(LinuxDistro.ALPINE)
        val agent = LinuxSetupScripts.agentWrapperScript()
        val gui = LinuxSetupScripts.guiScript(LinuxDistro.UBUNTU)
        assertTrue(ubuntu.contains("Downloading Node.js"))
        assertTrue(ubuntu.contains("--progress-bar"))
        assertTrue(ubuntu.contains("Done! Node ${'$'}(node -v) & git are ready."))
        assertTrue(alpine.contains("apk add --no-cache git curl ca-certificates nodejs npm python3"))
        assertTrue(agent.contains("--no-fund --no-audit --progress=true"))
        assertTrue(agent.contains("export DISPLAY=:1"))
        assertTrue(agent.contains("export NODE_OPTIONS=--dns-result-order=ipv4first"))
        assertTrue(agent.contains("/tmp/kubedroid-agent-install.lock"))
        assertTrue(gui.contains("</dev/null >/tmp/kubedroid-xvfb.log 2>&1 &"))
        assertTrue(gui.contains("</dev/null >/tmp/kubedroid-fluxbox.log 2>&1 &"))
        assertTrue(gui.contains("</dev/null >/tmp/kubedroid-x11vnc.log 2>&1 &"))
        assertTrue(gui.contains("Done! Desktop is ready."))
    }

    private fun assertShellParses(shell: String, script: File) {
        val result = ProcessBuilder(shell, "-n", script.absolutePath).start()
        val stderr = result.errorStream.bufferedReader().use { it.readText() }
        val stdout = result.inputStream.bufferedReader().use { it.readText() }
        assertEquals("$shell rejected ${script.name}: $stdout $stderr", 0, result.waitFor())
        assertTrue("$shell wrote stderr for ${script.name}: $stderr", stderr.isEmpty())
    }

    private fun hasBash(): Boolean = commandExists("bash")
    private fun hasPython(): Boolean = commandExists("python3")

    private fun commandExists(command: String): Boolean =
        ProcessBuilder("sh", "-c", "command -v $command >/dev/null 2>&1").start().waitFor() == 0

    private fun assertCommand(vararg arguments: String) {
        val process = ProcessBuilder(*arguments).start()
        val stderr = process.errorStream.bufferedReader().use { it.readText() }
        process.inputStream.close()
        assertEquals(0, process.waitFor())
        assertTrue(stderr.isEmpty())
    }
}
