package ai.kubedroid.feature.settings.inspector

/**
 * The installed-package list inside the BlackBox engine contains its own
 * virtualization framework/stub (`top.niunaijun.blackbox.*`, reported on
 * device as `top.niunaijun.blackbox.BlackBoxCore`) and the host app —
 * neither is a user-installed sandboxed APK, so neither gets rows or
 * action buttons in Tools & Storage.
 */
object SandboxApkFilter {
    const val BLACKBOX_PREFIX = "top.niunaijun.blackbox"

    /**
     * Defence in depth: the root filter lives in
     * [ai.kubedroid.core.apksandbox.ApkPackageManager.isUserInstalled];
     * this layer keeps the Settings UI on the exact same rules (host,
     * framework prefix with segment boundary, `BlackBoxCore` label).
     */
    fun visible(packageName: String, hostPackage: String): Boolean =
        ai.kubedroid.core.apksandbox.ApkPackageManager.isUserInstalled(
            packageName = packageName,
            hostPackage = hostPackage,
        )
}
