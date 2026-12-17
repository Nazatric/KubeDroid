package dev.nazatric.kubedroid.runtime.service

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import dev.nazatric.kubedroid.core.runtime.R
import dev.nazatric.kubedroid.core.runtime.RuntimeIpcProtocol
import dev.nazatric.kubedroid.core.runtime.RuntimeLifecycleState
import dev.nazatric.kubedroid.core.runtime.RuntimeServiceStateMachine
import dev.nazatric.kubedroid.core.runtime.RuntimeSnapshot
import dev.nazatric.kubedroid.core.runtime.WakeLockController

class WorkspaceRuntimeService : Service() {
    private lateinit var wakeLock: WakeLockController
    private val stateMachine = RuntimeServiceStateMachine()
    private val clients = mutableSetOf<Messenger>()
    private val serviceMessenger by lazy {
        Messenger(Handler(Looper.getMainLooper(), ::handleMessage))
    }

    override fun onCreate() {
        super.onCreate()
        wakeLock = WakeLockController(this)
    }

    override fun onBind(intent: Intent?): IBinder = serviceMessenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires promotion promptly. The channel is recreated before every promotion.
        ensureNotificationChannel()
        val initial = buildNotification()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, initial, type)

        if (intent?.action == ACTION_STOP) {
            stopRuntime()
            return START_NOT_STICKY
        }
        stateMachine.onStartRequested()
        stateMachine.onForegroundReady(System.currentTimeMillis())
        publishSnapshot()
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        wakeLock.release()
        stateMachine.onKeepAwakeChanged(false)
        stateMachine.onStopRequested()
        stateMachine.onStopped()
        publishSnapshot()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        wakeLock.release()
        if (stateMachine.snapshot.state != RuntimeLifecycleState.STOPPED) {
            stateMachine.onKeepAwakeChanged(false)
            stateMachine.onStopped()
            publishSnapshot()
        }
        clients.clear()
        super.onDestroy()
    }

    private fun handleMessage(message: Message): Boolean {
        when (message.what) {
            RuntimeIpcProtocol.MSG_REGISTER_CLIENT -> {
                message.replyTo?.let { clients += it }
                message.replyTo?.let { sendSnapshot(it) }
            }
            RuntimeIpcProtocol.MSG_UNREGISTER_CLIENT -> message.replyTo?.let { clients -= it }
            RuntimeIpcProtocol.MSG_SET_KEEP_AWAKE -> {
                val enabled = message.data.getBoolean(RuntimeIpcProtocol.KEY_KEEP_AWAKE, false)
                stateMachine.onKeepAwakeChanged(enabled)
                if (enabled) runCatching { wakeLock.acquire() } else wakeLock.release()
                publishSnapshot()
            }
            RuntimeIpcProtocol.MSG_UPDATE_SESSION_COUNT -> {
                stateMachine.onSessionCountChanged(message.data.getInt(RuntimeIpcProtocol.KEY_SESSION_COUNT, 0))
                publishSnapshot()
            }
            RuntimeIpcProtocol.MSG_REQUEST_STOP -> stopRuntime()
            RuntimeIpcProtocol.MSG_PING -> message.replyTo?.let { sendSnapshot(it) }
        }
        return true
    }

    private fun stopRuntime() {
        stateMachine.onStopRequested()
        wakeLock.release()
        stateMachine.onKeepAwakeChanged(false)
        stateMachine.onStopped()
        publishSnapshot()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Workspace")
                .setDescription("Keeps active sessions running in the background")
                .setSound(null, null)
                .setVibrationEnabled(false)
                .build()
            NotificationManagerCompat.from(this).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): android.app.Notification {
        val openIntent = Intent().setClassName(packageName, "dev.nazatric.kubedroid.MainActivity").apply {
            action = Intent.ACTION_MAIN
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            CONTENT_REQUEST_CODE,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = Intent(this, WorkspaceRuntimeService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            STOP_REQUEST_CODE,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (stateMachine.snapshot.keepAwakeEnabled) "Running · Screen awake" else "Running"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_kubedroid)
            .setContentTitle("KubeDroid")
            .setContentText(text)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, "Stop", stopPendingIntent)
            .build()
    }

    private fun publishSnapshot() {
        val snapshot = stateMachine.snapshot
        clients.toList().forEach { sendSnapshot(it, snapshot) }
        if (snapshot.state == RuntimeLifecycleState.RUNNING) {
            ensureNotificationChannel()
            runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification()) }
        }
    }

    private fun sendSnapshot(client: Messenger, snapshot: RuntimeSnapshot = stateMachine.snapshot) {
        runCatching { client.send(RuntimeIpcProtocol.snapshotMessage(snapshot)) }
            .onFailure { if (it is RemoteException) clients.remove(client) }
    }

    companion object {
        const val ACTION_START = "dev.nazatric.kubedroid.runtime.action.START"
        const val ACTION_STOP = "dev.nazatric.kubedroid.runtime.action.STOP"
        const val CHANNEL_ID = "kubedroid_runtime_channel"
        const val NOTIFICATION_ID = 2042
        private const val CONTENT_REQUEST_CODE = 2043
        private const val STOP_REQUEST_CODE = 2044
    }
}
