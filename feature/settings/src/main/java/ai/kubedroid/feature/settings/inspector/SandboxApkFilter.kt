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

    fun visible(packageName: String, hostPackage: String): Boolean {
        if (packageName == hostPackage) return false
        // Boundary-safe: prefix must end at a package-segment dot so a
        // lookalike like `top.niunaijun.blackboxx` stays visible.
        if (packageName == BLACKBOX_PREFIX) return false
        return !packageName.startsWith("$BLACKBOX_PREFIX.")
    }
}
