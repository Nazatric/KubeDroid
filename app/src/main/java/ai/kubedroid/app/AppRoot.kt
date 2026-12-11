package ai.kubedroid.app

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ai.kubedroid.core.data.UserSettings
import ai.kubedroid.feature.bootstrap.BootstrapScreen
import ai.kubedroid.feature.onboarding.OnboardingScreen
import ai.kubedroid.feature.onboarding.PreflightScreen
import ai.kubedroid.feature.settings.SettingsScreen
import ai.kubedroid.feature.workspace.WorkspaceScreen
import kotlinx.coroutines.launch

enum class Route { ONBOARDING, BOOTSTRAP, PREFLIGHT, WORKSPACE }

/**
 * Navigation graph: onboarding -> Linux sandbox bootstrap -> pre-flight
 * home, with Settings as a modal layer above whichever screen is active.
 */
@Composable
fun AppRoot(graph: AppGraph, settings: UserSettings) {
    var mainRoute by rememberSaveable {
        mutableStateOf(
            when {
                settings.onboardingComplete -> Route.BOOTSTRAP
                else -> Route.ONBOARDING
            },
        )
    }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    BackHandler(enabled = settingsOpen) { settingsOpen = false }

    when {
        settingsOpen -> SettingsScreen(
            onBack = { settingsOpen = false },
            settingsRepository = graph.settings,
            onSandboxReset = {
                settingsOpen = false
                mainRoute = Route.BOOTSTRAP
            },
        )
        mainRoute == Route.ONBOARDING -> OnboardingScreen(
            checker = graph.permissionChecker,
            onContinue = {
                scope.launch { graph.settings.setOnboardingComplete(true) }
                mainRoute = Route.BOOTSTRAP
            },
        )
        mainRoute == Route.BOOTSTRAP -> BootstrapScreen(
            onDone = { mainRoute = Route.PREFLIGHT },
        )
        mainRoute == Route.PREFLIGHT -> PreflightScreen(
            checker = graph.permissionChecker,
            systemInfo = graph.systemInfo,
            onOpenAppSettings = { settingsOpen = true },
            onRestartSetup = { mainRoute = Route.ONBOARDING },
            onEnterWorkspace = { mainRoute = Route.WORKSPACE },
        )
        mainRoute == Route.WORKSPACE -> WorkspaceScreen(
            onOpenSettings = { settingsOpen = true },
            onBackToSetup = { mainRoute = Route.ONBOARDING },
        )
        else -> Unit
    }
}
