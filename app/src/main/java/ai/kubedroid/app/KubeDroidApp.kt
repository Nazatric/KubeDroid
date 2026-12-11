package ai.kubedroid.app

import android.app.Application
import android.content.Context
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.apksandbox.ApkSandbox
import ai.kubedroid.core.data.SettingsRepository
import ai.kubedroid.core.data.settingsRepository
import ai.kubedroid.core.mcpserver.ApkTools
import ai.kubedroid.core.mcpserver.KubedroidMcpHost
import ai.kubedroid.core.mcpserver.SandboxTools
import ai.kubedroid.core.mcpserver.ToolRegistry
import ai.kubedroid.core.sandbox.SandboxPaths
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.feature.onboarding.AndroidSystemInfo
import ai.kubedroid.feature.onboarding.PermissionChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual dependency graph for the whole app. Each entry constructs one real
 * implementation; feature modules receive them directly instead of reaching
 * for a service locator.
 */
class AppGraph(context: Context) {
    val settings: SettingsRepository = context.settingsRepository()
    val permissionChecker: PermissionChecker = PermissionChecker(context)
    val systemInfo: AndroidSystemInfo = AndroidSystemInfo(context)
}

class KubeDroidApp : Application() {
    lateinit var graph: AppGraph
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Zero-root virtual engine (vendored BlackBox): must bind before any
        // virtual component can exist. Failure degrades apk_* tools only.
        ApkSandbox.attachBaseContext(this, base)
    }

    override fun onCreate() {
        super.onCreate()
        // Hydrates sandbox checkpoints before any screen can render them.
        SandboxRuntime.init(this)
        // Engine hooks + the UI agent local-socket server (Milestone 5).
        ApkSandbox.onCreate(this)
        graph = AppGraph(this)
        startMcpHostWithService()
    }

    /**
     * M4: the loopback MCP server lives exactly as long as the sandbox
     * foreground service — start on attach, stop on detach.
     */
    private fun startMcpHostWithService() {
        val registry = ToolRegistry()
            .registerAll(
                SandboxTools(
                    paths = SandboxPaths.from(this),
                    engineProvider = { SandboxRuntime.state.value.engine },
                    desktopAlive = { SandboxRuntime.desktopAlive() },
                    runningApks = { ApkPackageManager.runningPackages() },
                ).registry().snapshot(),
            )
            .registerAll(ApkTools(this).registry().snapshot())
        appScope.launch {
            SandboxRuntime.serviceAttached.collect { attached ->
                if (attached) {
                    KubedroidMcpHost.start(registry)
                } else {
                    KubedroidMcpHost.stop()
                }
            }
        }
    }
}
