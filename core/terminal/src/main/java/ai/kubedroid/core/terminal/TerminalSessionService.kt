package ai.kubedroid.core.terminal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Foreground service that keeps the terminal process's PTYs warm while the
 * app is backgrounded: a PARTIAL_WAKE_LOCK so the CPU keeps draining agent
 * output, and one persistent notification that tracks the active tab.
 *
 * Two notification states, both driven by [TerminalWorkspace]:
 *  - active: content title = the active tab's name;
 *  - idle (no guest output for 20s): content title flips to
 *    "Agent waiting for input" so the shade tells the user to go type.
 *
 * All process-lifetime state lives in the companion: [update] refreshes a
 * running instance directly (no intent round-trip, so background refreshes
 * never hit Android 12's background-FGS-start restriction) and only falls
 * back to [Context.startForegroundService] when the service is not up yet
 * — a background failure there is swallowed; the next foreground refresh
 * self-heals.
 */
class TerminalSessionService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var alive = false

    override fun onCreate() {
        super.onCreate()
        alive = true
        instance = this
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.terminal_notif_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.terminal_notif_channel_desc)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KubeDroid:terminal")
            .apply { acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(EXTRA_TITLE)
            ?: getString(R.string.terminal_notif_channel)
        val idle = intent?.getBooleanExtra(EXTRA_IDLE, false) ?: false
        val icon = intent?.getIntExtra(EXTRA_ICON, android.R.drawable.ic_dialog_info)
            ?: android.R.drawable.ic_dialog_info
        startForegroundCompat(buildNotification(title, idle, icon))
        return START_NOT_STICKY
    }

    /** Refreshes the persistent notification without re-entering FGS start. */
    internal fun refresh(title: String, idle: Boolean, iconRes: Int) {
        if (!alive) return
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification(title, idle, iconRes))
    }

    private fun buildNotification(title: String, idle: Boolean, iconRes: Int): Notification {
        val contentTitle = if (idle) getString(R.string.terminal_notif_idle) else title
        val contentText = if (idle) title else getString(R.string.terminal_notif_active)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val pending = launch?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(iconRes)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .apply { if (pending != null) setContentIntent(pending) }
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    override fun onDestroy() {
        alive = false
        if (instance === this) instance = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "kubedroid_terminal"
        private const val NOTIF_ID = 4401
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_IDLE = "idle"
        private const val EXTRA_ICON = "icon"

        @Volatile
        private var instance: TerminalSessionService? = null

        /**
         * Starts (or refreshes) the foreground notification for the active
         * tab. Safe to call every ticker beat from the UI.
         */
        fun update(context: Context, title: String, idle: Boolean, iconRes: Int) {
            val running = instance
            if (running != null) {
                running.refresh(title, idle, iconRes)
                return
            }
            val intent = Intent(context, TerminalSessionService::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_IDLE, idle)
                .putExtra(EXTRA_ICON, iconRes)
            // Background starts can throw on Android 12+; degrade to no
            // notification (tabs stay alive regardless) and self-heal on
            // the next foreground refresh.
            runCatching { context.startForegroundService(intent) }
        }

        /** Tears the service down when the last tab closes. */
        fun stop(context: Context) {
            context.stopService(Intent(context, TerminalSessionService::class.java))
        }
    }
}
