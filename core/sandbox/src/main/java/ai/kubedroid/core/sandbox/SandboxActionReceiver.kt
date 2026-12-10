package ai.kubedroid.core.sandbox

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles the notification Stop action. Runs in the app process, so it can
 * reach the runtime singleton directly: pipeline cancelled, shell and
 * desktop children killed, foreground service torn down.
 */
class SandboxActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == SandboxService.ACTION_STOP) {
            SandboxRuntime.stopSandbox()
        }
    }
}
