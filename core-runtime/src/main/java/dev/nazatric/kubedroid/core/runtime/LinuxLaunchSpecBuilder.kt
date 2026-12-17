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
    ): PtyLaunchSpec {
        listOf(workspaceDir, tmpDir).forEach { dir ->
            require(dir.isDirectory || dir.mkdirs()) { "Could not prepare terminal storage" }
        }
        if (engine == LinuxEngineType.FALLBACK_SHELL || distro == null) {
            return PtyLaunchSpec.localWorkspace(workspaceDir.parentFile ?: workspaceDir)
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
                addAll(shell)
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
                ).forEach { addAll(listOf("--env", it)) }
                add("--")
                addAll(shell)
            }
        }
        val environment = buildMap {
            put("TERM", "xterm-256color")
            put("COLORTERM", "truecolor")
            put("LANG", "C.UTF-8")
            if (isProot) {
                put("PROOT_LOADER", File(nativeLibraryDir, "libproot_loader.so").absolutePath)
                put("PROOT_TMP_DIR", tmp)
                put("PROOT_NO_SECCOMP", "1")
            }
            if (!isProot) put("LD_LIBRARY_PATH", nativeLibraryDir.absolutePath)
        }
        return PtyLaunchSpec(executable, args, workspace, environment)
    }
}
