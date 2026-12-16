package ai.kubedroid.core.sandbox

import android.content.Context
import android.content.Intent
import java.io.File
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Process-wide owner of the sandbox pipeline. Initialized once from
 * KubeDroidApp.onCreate, exposed to the UI as immutable StateFlows, and
 * bound to [SandboxService] while the foreground service is alive.
 */
object SandboxRuntime {

    private lateinit var appContext: Context
    private lateinit var store: BootstrapStore
    private lateinit var pipeline: BootstrapPipeline

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var service: SandboxService? = null

    @Volatile
    private var initialized = false

    // Composition-critical getters never throw: if init failed (recorded
    // as a crash at app start), screens observe a sane IDLE state instead
    // of an UninitializedPropertyAccessException mid-composition.
    private val unstartedState = kotlinx.coroutines.flow.MutableStateFlow(SandboxUiState())
    private val unstartedShell = kotlinx.coroutines.flow.MutableStateFlow<List<ShellLine>>(emptyList())
    private val unstartedDesktopStatus = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    val state: StateFlow<SandboxUiState>
        get() = if (initialized) pipeline.state else unstartedState

    val shellLines: StateFlow<List<ShellLine>>
        get() = if (initialized) pipeline.shellRing.snapshot else unstartedShell

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            store = BootstrapStore(appContext)
            pipeline = BootstrapPipeline(
                context = appContext,
                paths = SandboxPaths.from(appContext),
                store = store,
                scope = scope,
            )
            initialized = true
            // Blocking hydration: every screen and the service must observe
            // checkpointed state on their first frame, not a later emission.
            runBlocking { pipeline.hydrate() }
        }
    }

    private fun requirePipeline(): BootstrapPipeline {
        check(initialized) { "SandboxRuntime.init(context) must run in Application.onCreate" }
        return pipeline
    }

    // ------------------------------------------------------------- UI controls

    fun start() {
        startService()
        requirePipeline().start()
    }

    fun pause() = requirePipeline().pause()

    fun resume() {
        startService()
        requirePipeline().resume()
    }

    fun retry() {
        startService()
        requirePipeline().retry()
    }

    fun setBuildPack(enabled: Boolean) = requirePipeline().setBuildPack(enabled)

    /**
     * Phase C2: the ONE user-picked host folder bound into the guest at
     * `/workspace/project` (null = isolated /workspace, the default).
     * Applied when the guest session container starts; changing it while
     * a session is alive takes effect on the next sandbox start.
     */
    @Volatile
    var workspaceBind: Pair<String, String>? = null
        private set

    fun setWorkspaceBind(hostPath: String?) {
        val next = hostPath?.let { it to "/workspace/project" }
        if (workspaceBind == next) return
        workspaceBind = next
        // P0-7: the LIVE guest session was launched with the old bind
        // flags — stop it so the next ensure starts a clean session with
        // the new mount (serve/Xvfb children are reaped with it; the
        // workspace rebuilds adapters on its next start()).
        if (initialized) GuestSession.stopActive()
    }

    /** Host-side liveness of Xvfb + openbox (MCP `sandbox_status`). */
    fun desktopAlive(): Boolean =
        initialized && pipeline.supervisor.desktopAlive()

    /**
     * Live desktop-start progress (report bug 1): apt install lines
     * stream here while the desktop comes up; LivePreviewSheet shows
     * them under Start Desktop ("Installing Linux desktop packages
     * (tint2, pcmanfm, lxterminal)...").
     */
    val desktopStatus: StateFlow<String?>
        get() = if (initialized) pipeline.supervisor.desktopStatus else unstartedDesktopStatus

    fun setShellOpen(open: Boolean) = requirePipeline().setShellOpen(open)

    fun runShell(command: String) = requirePipeline().runShell(command)

    /**
     * Workspace entry (and engine attach): exactly ONE guest session plus
     * the Xvfb desktop stay alive — every later guest operation
     * multiplexes over that session (M6 single-session lease rule).
     */
    suspend fun ensureGuestSession() {
        if (!initialized) return
        // Best-effort by design (attach flows surface their own errors).
        // NO desktop inline (device: tab open must stay <5s warm) — the
        // app's desktop keeper brings the session up in the background.
        withContext(Dispatchers.IO) { pipeline.ensureRuntimeSession(withDesktop = false) }
    }

    /**
     * P0-4 + P1.5 (device video_2 01:07): Live Preview "Start Desktop" —
     * idempotent revive of the guest session + Xvfb :1 + openbox, now as
     * a Result: every guard and every startDesktop IOException (Xvfb
     * socket never created, openbox refused) reaches the sheet, which
     * shows progress while starting and the exact failure after.
     */
    suspend fun ensureDesktop(): Result<Unit> {
        if (!initialized) {
            return Result.failure(
                IllegalStateException("runtime not initialized — finish bootstrap first"),
            )
        }
        return withContext(Dispatchers.IO) { pipeline.ensureRuntimeSession() }
    }

    /**
     * Stop action (notification button): kills pipeline, shell and desktop
     * children, then tears the foreground service down.
     */
    fun stopSandbox() {
        if (!initialized) return
        pipeline.stopAll()
        service?.let { svc ->
            svc.stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE)
            svc.stopSelf()
        }
        service = null
    }

    /**
     * Inspector "Reset Sandbox": stop every container process and the
     * foreground service, wipe `filesDir/sandbox`, clear all bootstrap
     * checkpoints, then re-hydrate the pipeline to a clean IDLE state so
     * the bootstrap flow runs again from scratch.
     */
    suspend fun resetSandbox() = withContext(Dispatchers.IO) {
        stopSandbox()
        store.reset()
        runCatching { File(appContext.filesDir, SandboxPaths.ROOT_DIR).deleteRecursively() }
        pipeline.hydrate()
    }

    /** True while the foreground service is attached (notification visible). */
    fun serviceAttached(): Boolean = service != null

    // ----------------------------------------------------------- service bond

    private val _serviceAttached = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** True while [SandboxService] is alive — the MCP host follows this. */
    val serviceAttached: StateFlow<Boolean> = _serviceAttached

    fun attachService(svc: SandboxService) {
        service = svc
        _serviceAttached.value = true
        // The service may have been restarted by the system (START_STICKY):
        // Application.onCreate already hydrated checkpoints, so continue the
        // bootstrap if they say it was running.
        if (pipeline.state.value.phase == BootstrapPhase.RUNNING) pipeline.start()
    }

    fun detachService(svc: SandboxService) {
        if (service === svc) {
            service = null
            _serviceAttached.value = false
        }
    }

    /** Starts the FGS if it is not attached; safe from a foreground UI. */
    fun startService() {
        if (!initialized || service != null) return
        val intent = Intent(appContext, SandboxService::class.java)
        ContextCompat.startForegroundService(appContext, intent)
    }
}
