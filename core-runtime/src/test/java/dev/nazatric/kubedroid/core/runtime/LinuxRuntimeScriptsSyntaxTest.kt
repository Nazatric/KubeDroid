package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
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

        val rootfs = temporaryFolder.newFolder("rootfs")
        assertTrue(LinuxRuntimeScriptsSynchronizer.sync(rootfs, LinuxDistro.UBUNTU))
        assertShellParses("sh", File(rootfs, "etc/profile.d/kubedroid.sh"))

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
        val alpineGui = LinuxSetupScripts.guiScript(LinuxDistro.ALPINE)
        assertTrue(ubuntu.contains("Downloading Node.js"))
        assertTrue(ubuntu.contains("--progress-bar"))
        assertTrue(ubuntu.contains("Done! Node ${'$'}(node -v) & git are ready."))
        assertTrue(alpine.contains("apk add --no-cache git curl ca-certificates nodejs npm python3"))
        assertTrue(agent.contains("--no-fund --no-audit --progress=true"))
        assertTrue(agent.contains("export DISPLAY=:1"))
        assertTrue(agent.contains("export NODE_OPTIONS=--dns-result-order=ipv4first"))
        assertTrue(agent.contains("/tmp/kubedroid-agent-install.lock"))
        assertTrue(agent.contains("acp_cmd='opencode --print-logs acp'"))
        assertTrue(agent.contains("exec \"${'$'}@\""))
        assertTrue(gui.contains("tigervnc-standalone-server tigervnc-tools"))
        assertTrue(gui.contains("x11-utils xdotool wmctrl xclip procps"))
        assertTrue(gui.contains("start_daemon /tmp/kubedroid-xvnc.log"))
        assertTrue(gui.contains("start_daemon /tmp/kubedroid-xvfb.log"))
        assertTrue(gui.contains("start_daemon /tmp/kubedroid-fluxbox.log"))
        assertTrue(gui.contains("start_daemon /tmp/kubedroid-xterm.log"))
        assertTrue(gui.contains("start_daemon /tmp/kubedroid-x11vnc.log"))
        assertTrue(gui.contains("-interface 127.0.0.1 -localhost yes -nolisten tcp -rfbport"))
        assertTrue(gui.contains("HOST_PASSFILE=/workspace/.kubedroid/gui.passwd"))
        assertTrue(gui.contains("[ \"${'$'}(wc -c < \"${'$'}HOST_PASSFILE\" | tr -d ' ')\" = 8 ]"))
        assertTrue(gui.contains("READY ${'$'}PORT"))
        assertTrue(gui.contains("XVNC_FAILED"))
        assertTrue(gui.indexOf("python3 -c 'import socket") < gui.indexOf("start_daemon /tmp/kubedroid-fluxbox.log"))
        assertTrue(gui.contains("APP=\"${'$'}{2:-}\""))
        assertTrue(gui.contains("OPENED ${'$'}APP"))
        assertTrue(gui.contains("\"${'$'}@\" </dev/null >\"${'$'}log\" 2>&1 &"))
        assertTrue(gui.contains("x11vnc -storepasswd"))
        assertTrue(gui.contains("[ -s \"${'$'}PASSFILE\" ]"))
        assertTrue(gui.contains("mkdir -p /tmp/.X11-unix"))
        assertTrue(gui.contains("chmod 1777 /tmp/.X11-unix"))
        listOf("-noshm", "-noxrecord", "-noxfixes", "-noxdamage", "-xkb", "-forever", "-shared", "-localhost", "-wait 10", "-defer 10").forEach { assertTrue(gui.contains(it)) }
        assertTrue(gui.contains("-noreset -ac"))
        assertTrue(gui.contains("setsid \"${'$'}@\" </dev/null"))
        assertTrue(gui.contains("print_failure_logs"))
        assertTrue(gui.contains("tail -n 30 /tmp/kubedroid-xvnc.log"))
        assertTrue(gui.contains("Done! Desktop is ready."))
        assertTrue(alpineGui.contains("TigerVNC server unavailable; using Xvfb fallback"))
        assertTrue(alpineGui.contains("apk add --no-cache xvfb x11vnc fluxbox xterm xdpyinfo xdotool wmctrl xclip procps"))
    }

    @Test fun setupToolsExitsQuicklyWhenRequiredToolsAlreadyWork() {
        val bin = temporaryFolder.newFolder("ready-tools")
        writeTool(bin, "git", "echo git")
        writeTool(bin, "curl", "echo curl")
        writeTool(bin, "python3", "echo python")
        writeTool(bin, "node", "if [ \"${'$'}1\" = \"-p\" ]; then echo 0; else echo v22.24.0; fi")
        writeTool(bin, "npm", "echo 10.9.9")
        val script = File(temporaryFolder.root, "ubuntu-setup-tools")
        script.writeText(LinuxSetupScripts.setupToolsScript(LinuxDistro.UBUNTU), StandardCharsets.UTF_8)
        val start = System.nanoTime()
        val process = ProcessBuilder("sh", script.absolutePath).apply {
            environment()["PATH"] = "${bin.absolutePath}:${System.getenv("PATH")}"
        }.start()
        val stdout = process.inputStream.bufferedReader().use { it.readText() }
        val stderr = process.errorStream.bufferedReader().use { it.readText() }
        assertEquals(stderr, 0, process.waitFor())
        assertTrue(stdout.contains("Already set up! Node v22.24.0 & git are ready."))
        assertFalse(stdout.contains("apt-get update"))
        assertTrue("Setup fast path exceeded one second", System.nanoTime() - start < 1_000_000_000L)
    }

    private fun writeTool(directory: File, name: String, body: String) {
        val tool = File(directory, name)
        tool.writeText("#!/bin/sh\nset -eu\n$body\n")
        tool.setExecutable(true)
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
