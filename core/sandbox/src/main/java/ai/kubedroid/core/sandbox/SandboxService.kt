package ai.kubedroid.core.sandbox

import ai.kubedroid.core.common.Format
import ai.kubedroid.core.design.R as DesignR
import android.app.Notification
import android.app.NotificationChannel
import android.util.Log
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Special-use foreground service hosting the sandbox bootstrap and the
 * Xvfb/openbox supervisor. Android 14+ requires the `specialUse` type
 * (dataSync would hit the 6-hour cap); the ongoing notification carries a
 * working Stop action that tears everything down.
 */
class SandboxService : Service() {

    // Device report (P0): notification/collect failures inside this scope
    // must degrade to a log line, never an uncaught exception.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main +
            CoroutineExceptionHandler { _, error ->
                Log.e(TAG, "service scope failure", error)
            },
    )
    private var observeJob: Job? = null
    private var lastNotifyAt = 0L

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.sandbox_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.sandbox_notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            SandboxRuntime.stopSandbox()
            return START_NOT_STICKY
        }
        // Foreground immediately: the 5s contract starts at this call.
        // Android 12+/15+/16 enforce background-start, service-type and
        // notification-permission rules here — a SecurityException or
        // ForegroundServiceStartNotAllowedException must never kill the
        // process (device report: hard crash ~2s after workspace entry).
        try {
            startForegroundCompat(buildNotification(SandboxRuntime.state.value))
            SandboxRuntime.attachService(this)
        } catch (error: Throwable) {
            Log.e(TAG, "startForeground failed — stopping service", error)
            stopSelf()
            return START_NOT_STICKY
        }
        observeJob?.cancel()
        observeJob = scope.launch {
            SandboxRuntime.state.collect { state ->
                val now = System.currentTimeMillis()
                if (now - lastNotifyAt >= 500 || state.phase != BootstrapPhase.RUNNING) {
                    lastNotifyAt = now
                    runCatching {
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIFICATION_ID, buildNotification(state))
                    }.onFailure { Log.w(TAG, "notify failed", it) }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        observeJob?.cancel()
        scope.cancel()
        SandboxRuntime.detachService(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(state: SandboxUiState): Notification {
        val title: String
        val text: String
        when (state.phase) {
            BootstrapPhase.FAILED -> {
                title = getString(R.string.sandbox_stage_failed)
                text = state.error?.lineSequence()?.firstOrNull()
                    ?.take(120) ?: getString(R.string.sandbox_notification_idle)
            }
            BootstrapPhase.PAUSED -> {
                title = getString(R.string.sandbox_notification_paused)
                text = state.activeStage?.let { stageTitle(it) }
                    ?: getString(R.string.sandbox_notification_idle)
            }
            BootstrapPhase.COMPLETE -> {
                title = getString(R.string.sandbox_notification_complete)
                text = getString(R.string.sandbox_notification_complete_detail)
            }
            else -> {
                title = state.activeStage?.let { stageTitle(it) }
                    ?: getString(R.string.sandbox_notification_idle)
                val current = state.activeBytesCurrent
                val total = state.activeBytesTotal
                text = when {
                    current != null && total != null && total > 0 ->
                        "${Format.bytes(current)} / ${Format.bytes(total)}"
                    else ->
                        state.stageState(state.activeStage ?: BootstrapStage.KERNEL_PROBE)
                            .detail ?: getString(R.string.sandbox_notification_idle)
                }
            }
        }

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(this, SandboxService::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getBroadcast(
            this,
            1,
            Intent(this, SandboxActionReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            // Same dedicated plain vector as TerminalSessionService —
            // never a brand/mipmap icon (SystemUI rejects those).
            .setSmallIcon(DesignR.drawable.ic_stat_kubedroid)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.sandbox_notification_stop),
                    stopIntent,
                ).build(),
            )
            .build()
    }

    private fun stageTitle(stage: BootstrapStage): String = when (stage) {
        BootstrapStage.KERNEL_PROBE -> getString(R.string.sandbox_stage_kernel_probe)
        BootstrapStage.ENGINE_SETUP -> getString(R.string.sandbox_stage_engine_setup)
        BootstrapStage.ROOTFS -> getString(R.string.sandbox_stage_rootfs)
        BootstrapStage.TOOLSET -> getString(R.string.sandbox_stage_toolset)
        BootstrapStage.AGENTS -> getString(R.string.sandbox_stage_agents)
        BootstrapStage.SKILL -> getString(R.string.sandbox_stage_skill)
        BootstrapStage.DESKTOP -> getString(R.string.sandbox_stage_desktop)
        BootstrapStage.SELFTEST -> getString(R.string.sandbox_stage_selftest)
    }

    companion object {
        private const val TAG = "SandboxService"
        const val CHANNEL_ID = "kubedroid_sandbox"
        const val NOTIFICATION_ID = 42
        const val ACTION_STOP = "ai.kubedroid.core.sandbox.action.STOP"
    }
}
