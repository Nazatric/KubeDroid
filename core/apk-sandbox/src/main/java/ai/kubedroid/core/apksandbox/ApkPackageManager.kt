package ai.kubedroid.core.apksandbox

import android.content.Context
import java.io.File
import java.util.Locale
import top.niunaijun.blackbox.BlackBoxCore

/**
 * Thin facade over BlackBox's package APIs for the `apk_*` tools and the
 * Settings inspector. Install paths are jailed to [Context.getFilesDir]:
 * the Linux sandbox (and anything an agent drops into `sandbox/inbox`)
 * can hand us an APK file, but nothing outside our app data.
 */
object ApkPackageManager {

    data class InstallOutcome(val success: Boolean, val packageName: String, val message: String)

    data class InstalledApp(val packageName: String, val versionName: String?, val label: String)

    /**
     * Root predicate for "is this a real user-installed sandboxed APK?"
     * (device report: `top.niunaijun.blackbox.BlackBoxCore` — BlackBox's
     * own framework/stub — still listed). Hides the host app, every
     * `top.niunaijun.blackbox*` framework/proxy package (segment-boundary
     * safe, case-insensitive), and anything labelled `BlackBoxCore`.
     * Pure — unit-tested on the JVM without the BlackBox runtime.
     */
    fun isUserInstalled(packageName: String, hostPackage: String, label: String? = null): Boolean {
        if (packageName.isBlank()) return false
        if (packageName.equals(hostPackage, ignoreCase = true)) return false
        val name = packageName.lowercase(Locale.ROOT)
        if (name == BLACKBOX_PREFIX || name.startsWith("$BLACKBOX_PREFIX.")) return false
        if (label != null && label.equals(BLACKBOX_STUB_LABEL, ignoreCase = true)) return false
        return true
    }

    /** Resolves [path] (absolute or filesDir-relative) inside the jail. */
    fun jailedFile(context: Context, path: String): File {
        val raw = File(path)
        val resolved = if (raw.isAbsolute) raw else File(context.filesDir, path)
        val jail = context.filesDir.canonicalFile
        val canonical = resolved.canonicalFile
        require(canonical.path == jail.path || canonical.path.startsWith(jail.path + File.separator)) {
            "path escapes the app data jail: $path"
        }
        return canonical
    }

    fun install(context: Context, path: String): InstallOutcome {
        val file = jailedFile(context, path)
        require(file.isFile) { "no such APK file: $file" }
        val result = BlackBoxCore.get().installPackageAsUser(file, 0)
        return InstallOutcome(
            success = result.success,
            packageName = result.packageName.orEmpty(),
            message = result.msg.orEmpty(),
        )
    }

    fun uninstall(packageName: String) {
        BlackBoxCore.get().uninstallPackage(packageName)
    }

    fun clearData(packageName: String) {
        BlackBoxCore.get().clearPackage(packageName, 0)
    }

    fun launch(packageName: String): Boolean =
        BlackBoxCore.get().launchApk(packageName, 0)

    fun stop(packageName: String) {
        BlackBoxCore.get().stopPackage(packageName, 0)
    }

    fun installed(context: Context): List<InstalledApp> =
        BlackBoxCore.get().getInstalledPackages(0, 0)
            .mapNotNull { info ->
                val pkg = info.packageName ?: return@mapNotNull null
                val label = try {
                    info.applicationInfo
                        ?.let { context.packageManager.getApplicationLabel(it).toString() }
                        ?.takeIf { it.isNotBlank() }
                        ?: pkg
                } catch (_: Throwable) {
                    pkg
                }
                InstalledApp(pkg, info.versionName, label)
            }
            // Root-level filter: the Settings UI and the apk_* MCP tools
            // both read this list — the stub can never leak out of here.
            .filter { isUserInstalled(it.packageName, context.packageName, it.label) }
            .sortedBy { it.packageName }

    fun running(): List<SandboxUiAgent.RunningApk> =
        if (SandboxUiAgent.registered) SandboxUiAgent.runningApks() else emptyList()

    /** Host process pid — BlackBox runs guest activities in-process. */
    fun hostPid(): Int = android.os.Process.myPid()

    /**
     * Rolling logcat for the host process (guest + our lines), optionally
     * narrowed to one package name. `-d` dumps and exits; `--pid=` keeps
     * the container noise out.
     */
    fun logcat(lines: Int, packageName: String?): String {
        val command = mutableListOf("logcat", "-d", "-v", "brief", "-t", lines.toString())
        command += "--pid=${hostPid()}"
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
        process.waitFor()
        if (packageName.isNullOrBlank()) return output
        return output.lineSequence()
            .filter { it.contains(packageName) }
            .joinToString("\n")
    }

    /** Exposed for tests / status: package names of running guest apps. */
    fun runningPackages(): List<String> = running().map { it.packageName }.distinct()

    private const val BLACKBOX_PREFIX = "top.niunaijun.blackbox"
    private const val BLACKBOX_STUB_LABEL = "BlackBoxCore"
}
