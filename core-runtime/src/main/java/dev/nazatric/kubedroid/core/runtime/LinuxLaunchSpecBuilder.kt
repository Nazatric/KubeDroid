package dev.nazatric.kubedroid.core.runtime

import dev.nazatric.kubedroid.core.terminal.PtyLaunchSpec
import java.io.File

object LinuxLaunchSpecBuilder {
    fun build(
        distro: LinuxDistro?,
        engine: LinuxEngineType,
        nativeLibraryDir: File,
        rootfsDir: File,
        workspaceDir: File,
        tmpDir: File,
        command: List<String>? = null,
        commandEnvironment: Map<String, String> = emptyMap(),
    ): PtyLaunchSpec {
        require(commandEnvironment.keys.all { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) }) { "Invalid command environment" }
        listOf(workspaceDir, tmpDir).forEach { dir ->
            require(dir.isDirectory || dir.mkdirs()) { "Could not prepare terminal storage" }
        }
        if (engine == LinuxEngineType.FALLBACK_SHELL || distro == null) {
            val local = PtyLaunchSpec.localWorkspace(
                workspaceDir.parentFile ?: workspaceDir,
                environmentOverrides = mapOf("DISPLAY" to ":1") + commandEnvironment,
                workingDirectory = workspaceDir,
            )
            return if (command == null) local else local.copy(args = command)
        }
        val root = rootfsDir.absolutePath
        val workspace = workspaceDir.absolutePath
        val tmp = tmpDir.absolutePath
        val isProot = engine == LinuxEngineType.PROOT
        val executable = File(nativeLibraryDir, if (isProot) "libproot.so" else "libshroot_cli.so").absolutePath
        val shell = distro.loginShell
        val args = if (isProot) {
            buildList {
                addAll(listOf("-0", "--link2symlink", "-r", root))
                addAll(listOf("-b", "/dev", "-b", "/proc", "-b", "/sys"))
                addAll(listOf("-b", "$workspace:/workspace", "-w", "/workspace"))
                addAll(listOf("/usr/bin/env", "-i", "HOME=/workspace", "TERM=xterm-256color", "COLORTERM=truecolor", "LANG=C.UTF-8"))
                add("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
                add("PS1=~/workspace $ ")
                add("DISPLAY=:1")
                commandEnvironment.toSortedMap().forEach { (key, value) -> add("$key=$value") }
                addAll(command ?: shell)
            }
        } else {
            val shrootStore = File(requireNotNull(rootfsDir.parentFile), "shroot-library").absolutePath
            buildList {
                addAll(listOf("--runtime", nativeLibraryDir.absolutePath, "--library", shrootStore))
                addAll(listOf("login", distro.name.lowercase(), "--cwd", "/workspace"))
                addAll(listOf("--bind", workspace, "/workspace"))
                listOf(
                    "HOME=/workspace",
                    "TERM=xterm-256color",
                    "COLORTERM=truecolor",
                    "LANG=C.UTF-8",
                    "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                    "PS1=~/workspace $ ",
                    "DISPLAY=:1",
                ).forEach { addAll(listOf("--env", it)) }
                commandEnvironment.toSortedMap().forEach { (key, value) -> addAll(listOf("--env", "$key=$value")) }
                add("--")
                addAll(command ?: shell)
            }
        }
        val environment = buildMap {
            put("TERM", "xterm-256color")
            put("COLORTERM", "truecolor")
            put("LANG", "C.UTF-8")
            put("DISPLAY", ":1")
            put("LD_LIBRARY_PATH", nativeLibraryDir.absolutePath)
            if (isProot) {
                put("PROOT_LOADER", File(nativeLibraryDir, "libproot_loader.so").absolutePath)
                put("PROOT_TMP_DIR", tmp)
                put("PROOT_NO_SECCOMP", "1")
            }
        }
        return PtyLaunchSpec(executable, args, workspace, environment)
    }
}
