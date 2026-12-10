package ai.kubedroid.feature.onboarding

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Lifecycle of one onboarding permission as observed from the device. */
enum class Grant { GRANTED, PENDING, DENIED }

enum class PermissionKind { NOTIFICATIONS, BATTERY_OPTIMIZATION, OVERLAY }

/**
 * Reads the *real* device state for every onboarding permission.
 * The pure decision logic lives in [OnboardingGate]; this class only talks
 * to the platform.
 */
class PermissionChecker(private val context: Context) {

    fun checkAll(): Map<PermissionKind, Grant> = mapOf(
        PermissionKind.NOTIFICATIONS to notifications(),
        PermissionKind.BATTERY_OPTIMIZATION to batteryOptimization(),
        PermissionKind.OVERLAY to overlay(),
    )

    fun notifications(): Grant {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return Grant.GRANTED
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        return if (granted) Grant.GRANTED else if (askedNotifications) Grant.DENIED else Grant.PENDING
    }

    fun batteryOptimization(): Grant {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return if (powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
            Grant.GRANTED
        } else {
            Grant.PENDING
        }
    }

    fun overlay(): Grant =
        if (Settings.canDrawOverlays(context)) Grant.GRANTED else Grant.PENDING

    /**
     * A denial is only "permanent" once the system dialog has been answered with
     * "Don't allow" — recorded here so the card can switch to a settings deep link
     * instead of re-showing a dialog the OS will auto-reject.
     */
    fun markNotificationsAsked() {
        askedNotifications = true
    }

    private var askedNotifications: Boolean = false
}
