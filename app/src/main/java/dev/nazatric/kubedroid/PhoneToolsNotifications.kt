package dev.nazatric.kubedroid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.content.ContextCompat

internal fun showPhoneToolsTestNotification(context: Context, message: String = "Phone Tools are ready."): Boolean {
    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channelId = "phone-tools"
    manager.createNotificationChannel(NotificationChannel(channelId, "Phone Tools", NotificationManager.IMPORTANCE_DEFAULT))
    val notification = Notification.Builder(context, channelId)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("KubeDroid test alert")
        .setContentText(message)
        .setAutoCancel(true)
        .build()
    return runCatching { manager.notify(TEST_NOTIFICATION_ID, notification); true }.getOrDefault(false)
}

private const val TEST_NOTIFICATION_ID = 411
