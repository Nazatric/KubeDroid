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
        writeExecutable(File(bin, SETUP_TOOLS), LinuxSetupScripts.setupToolsScript(distro))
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
        check(target.setExecutable(true, false) || target.canExecute()) { "Could not enable Linux command" }
    }

    private const val SETUP_TOOLS = "kubedroid-setup-tools"
    private const val AGENT_WRAPPER = "kubedroid-agent"
    private const val PROFILE_SCRIPT = "kubedroid.sh"
    private const val PROFILE_TEXT = "export HOME=/workspace\nexport TERM=xterm-256color\nexport PS1='~/workspace $ '\ncd /workspace\n"
}
