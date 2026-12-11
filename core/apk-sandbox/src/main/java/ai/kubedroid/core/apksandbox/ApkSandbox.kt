package ai.kubedroid.core.apksandbox

import android.app.Application
import android.content.Context
import android.util.Log
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.ClientConfiguration

/**
 * Zero-root entry point for the vendored BlackBox engine (`:third_party:bcore`).
 *
 * The init sequence mirrors BlackBox's own host app exactly — it must run in
 * [Application.attachBaseContext] (before any virtual component can exist)
 * and again in [Application.onCreate] for system hooks:
 *
 *  1. `closeCodeInit()`            — early reflection tweak
 *  2. `onBeforeMainApplicationAttach`
 *  3. `doAttachBaseContext(ctx, ClientConfiguration)` — engine bind
 *  4. `onAfterMainApplicationAttach`
 *  5. `doCreate()` (onCreate)       — installs system hooks, brings up the
 *                                     `:black` service process on demand
 *
 * No root, no Shizuku, no ADB: everything is userspace inside our own app
 * process (BlackBox's documented "No Root Required" mode). Every step is
 * individually guarded — a failed step logs and degrades instead of killing
 * the host app, and the `apk_*` tools surface the degraded state.
 */
object ApkSandbox {
    private const val TAG = "KubeDroidApkSandbox"

    /** True once [attachBaseContext] + [onCreate] both completed without a fatal error. */
    @Volatile
    var initialized: Boolean = false
        private set

    /** Last init failure message, surfaced by `sandbox_status` when degraded. */
    @Volatile
    var initError: String? = null
        private set

    private var agentRegistered = false

    /** Call from `Application.attachBaseContext`, immediately after super. */
    fun attachBaseContext(app: Application, base: Context) {
        step("closeCodeInit") { BlackBoxCore.get().closeCodeInit() }
        step("onBeforeMainApplicationAttach") {
            BlackBoxCore.get().onBeforeMainApplicationAttach(app, base)
        }
        step("doAttachBaseContext") {
            BlackBoxCore.get().doAttachBaseContext(base, configuration(base))
        }
        step("onAfterMainApplicationAttach") {
            BlackBoxCore.get().onAfterMainApplicationAttach(app, base)
        }
    }

    /** Call from `Application.onCreate`. */
    fun onCreate(app: Application) {
        step("doCreate") { BlackBoxCore.get().doCreate() }
        step("registerAgent") {
            if (!agentRegistered) {
                agentRegistered = true
                SandboxUiAgent.register(app)
            }
        }
        step("agentServer") { AgentServer.ensureStarted() }
        initialized = initError == null
    }

    /**
     * Host configuration: our package, no daemon keep-alive (the `:black`
     * service process is recreated on demand), launcher trampoline on (the
     * stock BlackBox launch path), everything else library defaults.
     */
    private fun configuration(context: Context): ClientConfiguration =
        object : ClientConfiguration() {
            override fun getHostPackageName(): String = context.packageName

            override fun isEnableDaemonService(): Boolean = false

            override fun isHideRoot(): Boolean = false

            override fun isUseVpnNetwork(): Boolean = false

            override fun isDisableFlagSecure(): Boolean = false

            override fun requestInstallPackage(file: java.io.File?, userId: Int): Boolean = false
        }

    private inline fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            initError = "$name: ${t.message ?: t::class.java.simpleName}"
            Log.e(TAG, "init step '$name' failed", t)
        }
    }
}
