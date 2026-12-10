package ai.kubedroid.app

import android.content.Context
import android.app.Application
import ai.kubedroid.core.data.SettingsRepository
import ai.kubedroid.core.data.settingsRepository
import ai.kubedroid.feature.onboarding.AndroidSystemInfo
import ai.kubedroid.feature.onboarding.PermissionChecker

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

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}
