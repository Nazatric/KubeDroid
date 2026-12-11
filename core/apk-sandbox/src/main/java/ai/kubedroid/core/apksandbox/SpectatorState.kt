package ai.kubedroid.core.apksandbox

/**
 * Pure state machine for the read-only Live Spectator (Workspace top bar).
 *
 * The spectator has exactly two preview surfaces — the APK Sandbox (BlackBox
 * virtual app) and the Linux Xvfb desktop — plus Closed. It is strictly
 * one-way data: frames flow in, nothing is ever injected back (touch
 * forwarding lives outside this machine by design). Emergency stop always
 * collapses to Closed after reporting what it killed.
 *
 * JVM-pure so the full transition table is unit tested without Android.
 */
data class SpectatorState(
    val surface: Surface = Surface.CLOSED,
    /** Package shown in the header while [Surface.APK] is open, if known. */
    val apkPackage: String? = null,
    /** Frame counter for the open surface (drives FPS + freshness). */
    val frame: Long = 0,
    /** Timestamp of the last frame, epoch ms; 0 = none yet. */
    val lastFrameAt: Long = 0,
    /** True while the background poller may run (open surfaces only). */
    val polling: Boolean = false,
    /** Set when Emergency Stop fired; UI shows it once. */
    val emergency: Boolean = false,
) {
    enum class Surface { CLOSED, APK, LINUX }

    fun openApk(pkg: String, at: Long): SpectatorState = SpectatorState(
        surface = Surface.APK,
        apkPackage = pkg,
        frame = 0,
        lastFrameAt = at,
        polling = true,
    )

    fun openLinux(at: Long): SpectatorState = SpectatorState(
        surface = Surface.LINUX,
        apkPackage = null,
        frame = 0,
        lastFrameAt = at,
        polling = true,
    )

    /** Toggle: opening the same surface again closes it. */
    fun toggle(target: Surface, pkg: String?, at: Long): SpectatorState = when {
        surface == target -> close()
        target == Surface.APK && pkg != null -> openApk(pkg, at)
        target == Surface.LINUX -> openLinux(at)
        else -> this
    }

    fun close(): SpectatorState = SpectatorState()

    /** A frame arrived from the poller; ignored while closed. */
    fun onFrame(at: Long): SpectatorState =
        if (polling) copy(frame = frame + 1, lastFrameAt = at) else this

    /**
     * Emergency Stop: collapse to closed, flag the event, and let the caller
     * perform the two real side effects (kill the agent turn + stop the APK).
     * Returns the new state plus what the caller must do — kept pure by
     * returning [StopPlan] instead of executing anything.
     */
    fun emergencyStop(): Pair<SpectatorState, StopPlan> {
        val plan = when (surface) {
            Surface.APK -> StopPlan(stopApk = true, killAgentTurn = true)
            Surface.LINUX -> StopPlan(stopApk = false, killAgentTurn = true)
            Surface.CLOSED -> StopPlan(stopApk = false, killAgentTurn = true)
        }
        return copy(
            surface = Surface.CLOSED,
            apkPackage = null,
            polling = false,
            emergency = true,
        ) to plan
    }

    /** Acknowledges the emergency banner (UI calls after showing it). */
    fun acknowledgeEmergency(): SpectatorState = copy(emergency = false)

    /**
     * Freshness gate for frame-driven UI: polling only while a surface is
     * open, and a frame counts as stale after [STALE_AFTER_MS].
     */
    fun shouldPoll(now: Long): Boolean =
        polling && surface != Surface.CLOSED && now - lastFrameAt >= MIN_FRAME_INTERVAL_MS

    companion object {
        const val MIN_FRAME_INTERVAL_MS = 250L
        const val STALE_AFTER_MS = 5_000L
    }
}

/** Side effects the UI must perform after [SpectatorState.emergencyStop]. */
data class StopPlan(val stopApk: Boolean, val killAgentTurn: Boolean)
