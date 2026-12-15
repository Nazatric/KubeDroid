package ai.kubedroid.feature.settings.inspector

import java.io.File

/**
 * Guest `/workspace` APK helpers (Part 2, Sandboxed APKs): the guest
 * path is rootfs-backed, so host-side file walks are instant — clones
 * and AI-built APKs land here for the agents, and discovery feeds the
 * settings list. Pure JVM — unit-tested without a device.
 */
object ApkWorkspace {

    /** `<rootfs>/workspace/apks` — where Clone drops copies. */
    fun guestApkDir(rootfs: File): File = File(rootfs, "workspace/apks")

    /**
     * Every `*.apk` under `<rootfs>/workspace` (depth ≤ 4, sorted,
     * `/`-normalized, `..`-free relative paths — safe to join back).
     */
    fun discover(rootfs: File): List<String> {
        val workspace = File(rootfs, "workspace")
        if (!workspace.isDirectory) return emptyList()
        return workspace.walkTopDown()
            .maxDepth(4)
            .filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            .map { it.relativeTo(workspace).path.replace(File.separatorChar, '/') }
            .filter { !it.contains("..") }
            .sorted()
            .toList()
    }
}
