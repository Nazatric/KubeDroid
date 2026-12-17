package dev.nazatric.kubedroid.core.runtime

import java.io.File

/** Linux process backend selected from kernel support and packaged executable files. */
enum class LinuxEngineType { SHROOT, PROOT, FALLBACK_SHELL }

object LinuxEngineDetector {
    fun parseKernelVersion(release: String): Pair<Int, Int>? {
        val match = Regex("^(\\d+)\\.(\\d+)(?:\\.|-|$)").find(release.trim()) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        return major to minor
    }

    fun detect(release: String, nativeLibraryDir: File): LinuxEngineType {
        val version = parseKernelVersion(release)
        val shrootCli = File(nativeLibraryDir, "libshroot_cli.so")
        val shrootHelpers = listOf("image", "run", "supervisor", "bootstrap", "service")
            .map { File(nativeLibraryDir, "libshroot_guest_$it.so") }
        val supportsShroot = version != null && (version.first > 5 || version.first == 5 && version.second >= 15)
        if (supportsShroot && shrootCli.isFile && shrootCli.canExecute() &&
            File(nativeLibraryDir, "libshroot.so").isFile && shrootHelpers.all { it.isFile && it.canExecute() }
        ) {
            return LinuxEngineType.SHROOT
        }
        val proot = File(nativeLibraryDir, "libproot.so")
        val loader = File(nativeLibraryDir, "libproot_loader.so")
        return if (proot.isFile && proot.canExecute() && loader.isFile && loader.canExecute()) {
            LinuxEngineType.PROOT
        } else {
            LinuxEngineType.FALLBACK_SHELL
        }
    }
}
