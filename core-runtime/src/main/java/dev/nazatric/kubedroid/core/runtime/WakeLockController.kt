package dev.nazatric.kubedroid.core.runtime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/** Owns a renewable, non-reference-counted partial wake lock with a hard safety timeout. */
class WakeLockController(context: Context) {
    private val lock: PowerManager.WakeLock? =
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            WAKE_LOCK_TAG,
        )?.apply { setReferenceCounted(false) }
    private val handler = Handler(Looper.getMainLooper())
    private var enabled = false
    private val renewal = object : Runnable {
        override fun run() {
            synchronized(this@WakeLockController) {
                if (!enabled) return
                runCatching {
                    lock?.let { wakeLock ->
                        if (wakeLock.isHeld) wakeLock.release()
                        wakeLock.acquire(MAX_HOLD_MILLIS)
                    }
                }
                if (enabled) handler.postDelayed(this, RENEW_AFTER_MILLIS)
            }
        }
    }

    @Synchronized
    fun acquire() {
        val wakeLock = lock ?: return
        enabled = true
        if (!wakeLock.isHeld) runCatching { wakeLock.acquire(MAX_HOLD_MILLIS) }
        handler.removeCallbacks(renewal)
        handler.postDelayed(renewal, RENEW_AFTER_MILLIS)
    }

    @Synchronized
    fun release() {
        enabled = false
        handler.removeCallbacks(renewal)
        val wakeLock = lock ?: return
        if (wakeLock.isHeld) runCatching { wakeLock.release() }
    }

    companion object {
        const val WAKE_LOCK_TAG = "KubeDroid:WorkspaceWakeLock"
        const val MAX_HOLD_MILLIS = 12L * 60L * 60L * 1000L
        const val RENEW_AFTER_MILLIS = 11L * 60L * 60L * 1000L
    }
}
