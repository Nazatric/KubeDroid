package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Keeps app-owned Linux entry points current on root filesystems created by older app versions. */
object LinuxRuntimeScriptsSynchronizer {
    fun sync(rootfsDir: File, distro: LinuxDistro): Boolean {
        if (!rootfsDir.isDirectory) return false
        val binaryDirectory = File(rootfsDir, "usr/local/bin")
        val profileDirectory = File(rootfsDir, "etc/profile.d")
        if (!binaryDirectory.exists() && !binaryDirectory.mkdirs()) error("Could not prepare Linux commands")
        if (!profileDirectory.exists() && !profileDirectory.mkdirs()) error("Could not prepare Linux profile")
        writeExecutable(File(binaryDirectory, SETUP_TOOLS), LinuxSetupScripts.setupToolsScript(distro))
        writeExecutable(File(binaryDirectory, AGENT_WRAPPER), LinuxSetupScripts.agentWrapperScript())
        writeExecutable(File(binaryDirectory, GUI_HELPER), LinuxSetupScripts.guiScript(distro))
        writeExecutable(File(binaryDirectory, MCP_STDIO_BRIDGE), MCP_STDIO_BRIDGE_SCRIPT)
        writeExecutable(File(profileDirectory, PROFILE_SCRIPT), PROFILE_TEXT)
        return true
    }

    /** Copies the same app-owned scripts into the host workspace exposed to Linux at /workspace. */
    fun syncWorkspace(workspaceDirectory: File, distro: LinuxDistro): Boolean {
        if (!workspaceDirectory.exists() && !workspaceDirectory.mkdirs()) return false
        if (!workspaceDirectory.isDirectory) return false
        val bin = File(workspaceDirectory, ".kubedroid/bin")
        if (!bin.exists() && !bin.mkdirs()) error("Could not prepare workspace commands")
        writeExecutable(File(bin, AGENT_WRAPPER), LinuxSetupScripts.agentWrapperScript())
        writeExecutable(File(bin, GUI_HELPER), LinuxSetupScripts.guiScript(distro))
        writeExecutable(File(bin, SETUP_TOOLS), LinuxSetupScripts.setupToolsScript(distro))
        writeExecutable(File(bin, MCP_STDIO_BRIDGE), MCP_STDIO_BRIDGE_SCRIPT)
        return true
    }

    private fun writeExecutable(target: File, contents: String) {
        val temporary = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
        FileOutputStream(temporary).use { output ->
            output.write(contents.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        try {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
        target.setReadable(false, false)
        target.setWritable(false, false)
        target.setExecutable(false, false)
        val permissionsSet = target.setReadable(true, false) && target.setWritable(true, true) && target.setExecutable(true, false)
        check(permissionsSet || target.canExecute()) { "Could not enable Linux command" }
    }

    private const val SETUP_TOOLS = "kubedroid-setup-tools"
    private const val AGENT_WRAPPER = "kubedroid-agent"
    private const val GUI_HELPER = "kubedroid-gui"
    private const val MCP_STDIO_BRIDGE = "kubedroid-mcp-stdio"
    private const val PROFILE_SCRIPT = "kubedroid.sh"
    private val MCP_STDIO_BRIDGE_SCRIPT = """#!/usr/bin/env python3
import json
import os
import sys
import urllib.request

url = os.environ.get("KUBEDROID_MCP_URL", "")
token = os.environ.get("KUBEDROID_MCP_TOKEN", "")

def error_reply(request_id, code, message):
    return {"jsonrpc": "2.0", "id": request_id, "error": {"code": code, "message": message}}

for line in sys.stdin:
    request = None
    try:
        request = json.loads(line)
        if not url or not token:
            raise RuntimeError("MCP endpoint is not configured")
        data = json.dumps(request, separators=(",", ":")).encode("utf-8")
        headers = {
            "Authorization": "Bearer " + token,
            "Origin": "http://localhost",
            "Content-Type": "application/json",
            "MCP-Protocol-Version": "2024-11-05",
        }
        call = urllib.request.Request(url, data=data, headers=headers, method="POST")
        with urllib.request.urlopen(call, timeout=10) as response:
            body = response.read()
        if "id" in request and body:
            sys.stdout.write(body.decode("utf-8") + "\n")
            sys.stdout.flush()
    except Exception:
        if request is None:
            reply = error_reply(None, -32700, "Parse error")
        elif isinstance(request, dict) and "id" in request:
            reply = error_reply(request.get("id"), -32603, "MCP request failed")
        else:
            reply = None
        if reply is not None:
            sys.stdout.write(json.dumps(reply, separators=(",", ":")) + "\n")
            sys.stdout.flush()
"""
    private const val PROFILE_TEXT = "export HOME=/workspace\nexport TERM=xterm-256color\nexport DISPLAY=:1\nexport PS1='~/workspace $ '\ncd /workspace\n"
}
