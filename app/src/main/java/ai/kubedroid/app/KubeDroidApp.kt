package ai.kubedroid.app

import android.app.Application
import android.content.Context
import android.util.Log
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.apksandbox.ApkSandbox
import ai.kubedroid.core.data.CrashLog
import ai.kubedroid.core.data.SettingsRepository
import ai.kubedroid.core.data.settingsRepository
import ai.kubedroid.core.mcpserver.ApkTools
import ai.kubedroid.core.mcpserver.KubedroidMcpHost
import ai.kubedroid.core.mcpserver.SandboxTools
import ai.kubedroid.core.mcpserver.ToolRegistry
import ai.kubedroid.core.agentbridge.SharedBrainSync
import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.GuestSession
import ai.kubedroid.core.sandbox.McpEndpoint
import ai.kubedroid.core.sandbox.SandboxPaths
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.feature.onboarding.AndroidSystemInfo
import ai.kubedroid.feature.onboarding.PermissionChecker
import kotlinx.coroutines.CoroutineExceptionHandler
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

    // Device report (P0): a Ktor bind, session, or engine failure inside a
    // background launch must never take the Android process down — the
    // handler records it and the UI surfaces it as an inline banner.
    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, error ->
                recordCrash(Thread.currentThread(), error)
            },
    )

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Zero-root virtual engine (vendored BlackBox): must bind before any
        // virtual component can exist. Failure degrades apk_* tools only.
        ApkSandbox.attachBaseContext(this, base)
    }

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        // Hydrates sandbox checkpoints before any screen can render them.
        // A failure here would otherwise explode later in composition with
        // no trace — record it and let the safe state getters degrade.
        runCatching { SandboxRuntime.init(this) }
        // Phase C2: re-apply the persisted workspace-folder bind (null =
        // isolated /workspace) before any session can start.
        runCatching {
            SandboxRuntime.setWorkspaceBind(
                ai.kubedroid.core.data.WorkspaceFolderStore(this).hostPath,
            )
        }
            .onFailure { recordCrash(Thread.currentThread(), it) }
        // Engine hooks + the UI agent local-socket server (Milestone 5).
        runCatching { ApkSandbox.onCreate(this) }
            .onFailure { recordCrash(Thread.currentThread(), it) }
        graph = AppGraph(this)
        runCatching { startMcpHostWithService() }
            .onFailure { recordCrash(Thread.currentThread(), it) }
        runCatching { startSharedBrainSync() }
            .onFailure { recordCrash(Thread.currentThread(), it) }
    }

    /**
     * Stage 3: once the guest session exists and the MCP host has
     * published its loopback endpoint, sync skills + the `kubedroid` MCP
     * entry into `opencode.json` and `~/.claude/.mcp.json` (SharedBrainSync
     * is an idempotent jq merge — only our subtree is owned). The loop
     * re-arms when the endpoint changes (port fallback / host rebind) and
     * waits through bootstrap: `jq` lands with the TOOLSET stage, so an
     * early attempt simply fails and retries.
     */
    private fun startSharedBrainSync() {
        val paths = SandboxPaths.from(this)
        appScope.launch {
            var syncedKey: String? = null
            while (true) {
                kotlinx.coroutines.delay(2_000)
                val engine = SandboxRuntime.state.value.engine ?: continue
                val url = McpEndpoint.url ?: continue
                val token = McpEndpoint.token ?: continue
                val key = "$url|$token"
                if (key == syncedKey) continue
                val session = GuestSession.activeFor(engine) ?: continue
                val report = runCatching {
                    SharedBrainSync.sync(ContainerRunner(paths), engine, url, token)
                }.getOrNull() ?: continue
                if (report.ok) {
                    syncedKey = key
                    // Releases the opencode/claude spawn gate: the tab
                    // must never start against a stale port/token file.
                    SharedBrainSync.markSynced(key)
                } else {
                    Log.w(TAG, "shared brain sync pending: ${report.skills} / ${report.brain}")
                }
            }
        }
    }

    /**
     * Full stack traces survive the process: written to
     * `filesDir/last_crash.txt` before the system handler runs, surfaced
     * by Settings → About & Diagnostics → Last Crash Log.
     */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            recordCrash(thread, error)
            if (containsBindException(error)) {
                // P0-3: a BindException (loopback MCP port race) escapes on
                // a Ktor/dispatcher thread — record it but NEVER hand it to
                // the system handler, which would kill the process. The
                // host re-probes its port on the next start.
                Log.e(TAG, "BindException swallowed (process kept alive)", error)
                return@setDefaultUncaughtExceptionHandler
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Walks the cause chain — Ktor wraps engine bind failures. */
    private fun containsBindException(error: Throwable): Boolean {
        var current: Throwable? = error
        val seen = mutableSetOf<Throwable>()
        while (current != null && seen.add(current)) {
            if (current is java.net.BindException) return true
            current = current.cause
        }
        return false
    }

    private fun recordCrash(thread: Thread, error: Throwable) {
        runCatching { CrashLog.record(this, thread, error) }
            .onFailure { Log.e(TAG, "crash log write failed", error) }
    }

    /**
     * M4: the loopback MCP server lives exactly as long as the sandbox
     * foreground service — but it starts eagerly too, so adapter boots
     * always find a published [ai.kubedroid.core.sandbox.McpEndpoint]
     * (device report: `kubedroid` MCP entries were written as `{}` when
     * the host had not bound yet, parsing as `missing url/command`).
     * The service watcher only stops the host after a real detach.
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
        // Eager bind (guarded): publish the endpoint before any adapter
        // runs SharedBrainSync. A bind failure is logged, not fatal.
        KubedroidMcpHost.start(registry).onFailure { error ->
            Log.w(TAG, "eager MCP host start failed: ${error.message}")
        }
        var wasAttached = false
        appScope.launch {
            SandboxRuntime.serviceAttached.collect { attached ->
                runCatching {
                    when {
                        attached -> {
                            KubedroidMcpHost.start(registry)
                                .onFailure { error ->
                                    Log.w(TAG, "MCP host start failed: ${error.message}")
                                }
                            wasAttached = true
                        }
                        // Only a genuine detach stops the host — the eager
                        // start above must not be undone by the first
                        // `false` emission before the service attaches.
                        wasAttached -> {
                            KubedroidMcpHost.stop()
                            wasAttached = false
                        }
                        else -> Unit
                    }
                }.onFailure { recordCrash(Thread.currentThread(), it) }
            }
        }
    }

    private companion object {
        const val TAG = "KubeDroidApp"
    }
}
