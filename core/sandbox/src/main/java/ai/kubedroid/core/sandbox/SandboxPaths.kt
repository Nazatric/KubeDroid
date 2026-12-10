package ai.kubedroid.core.sandbox

import android.content.Context
import java.io.File

/**
 * Every sandbox artifact lives under `filesDir/sandbox` (plus the read-only
 * engine binaries in `nativeLibraryDir`). Host storage paths such as
 * `/sdcard` are never part of this tree and never enter a container command —
 * [SandboxCommand.assertNoHostStorage] enforces that at build time.
 */
data class SandboxPaths(
    /** filesDir/sandbox — the single jail root. */
    val root: File,
    /** filesDir/sandbox/rootfs — PRoot Ubuntu tree (Shroot stores its own). */
    val rootfs: File,
    /** filesDir/sandbox/downloads — resumable pinned downloads. */
    val downloads: File,
    /** filesDir/sandbox/shroot-library — Shroot environment catalog. */
    val shrootLibrary: File,
    /** filesDir/sandbox/runtime-lib — libtalloc/libandroid-shmem for PRoot. */
    val runtimeLib: File,
    /** filesDir/sandbox/tmp — scratch (resolv.conf, npm pack output). */
    val tmp: File,
    /** applicationInfo.nativeLibraryDir — read-only engine binaries. */
    val nativeLibDir: File,
) {
    val shrootCli: File get() = File(nativeLibDir, NativeEngine.SHROOT_CLI)
    val proot: File get() = File(nativeLibDir, NativeEngine.PROOT)
    val prootLoader: File get() = File(nativeLibDir, NativeEngine.PROOT_LOADER)
    val busybox: File get() = File(nativeLibDir, NativeEngine.BUSYBOX)

    /**
     * Shroot runtime helpers ship beside the CLI in nativeLibraryDir (the
     * only location where Android is guaranteed to allow execve) — the APK
     * is the single source, nothing is extracted for the engine itself.
     */
    fun shrootRuntimeDir(): File = nativeLibDir

    fun ensure(): SandboxPaths {
        listOf(root, rootfs, downloads, shrootLibrary, runtimeLib, tmp)
            .forEach { it.mkdirs() }
        return this
    }

    companion object {
        const val ROOT_DIR = "sandbox"

        fun from(context: Context): SandboxPaths {
            val filesDir = context.filesDir
            val root = File(filesDir, ROOT_DIR)
            return SandboxPaths(
                root = root,
                rootfs = File(root, "rootfs"),
                downloads = File(root, "downloads"),
                shrootLibrary = File(root, "shroot-library"),
                runtimeLib = File(root, "runtime-lib"),
                tmp = File(root, "tmp"),
                nativeLibDir = File(context.applicationInfo.nativeLibraryDir),
            ).ensure()
        }
    }
}
