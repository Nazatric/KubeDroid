package ai.kubedroid.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.data.CrashLog
import ai.kubedroid.core.data.UserSettings
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.feature.bootstrap.BootstrapScreen
import ai.kubedroid.feature.onboarding.OnboardingGate
import ai.kubedroid.feature.onboarding.OnboardingScreen
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.feature.onboarding.PreflightScreen
import ai.kubedroid.feature.settings.SettingsRoute
import ai.kubedroid.feature.settings.SettingsScreen
import ai.kubedroid.feature.workspace.WorkspaceScreen
import kotlinx.coroutines.launch

enum class Route { ONBOARDING, BOOTSTRAP, PREFLIGHT, WORKSPACE }

/**
 * Initial route at process start (device A5): every launch used to force
 * Permissions -> Continue -> System Pre-flight even when everything was
 * already granted and bootstrapped. Pure so it is unit-tested:
 * missing permissions -> Onboarding; permissions but no sandbox yet ->
 * Bootstrap; permissions AND bootstrap -> straight into Workspace.
 * System Pre-flight stays reachable from Settings -> About at any time.
 */
internal fun computeStartRoute(permissionsGranted: Boolean, bootstrapped: Boolean): Route = when {
    !permissionsGranted -> Route.ONBOARDING
    !bootstrapped -> Route.BOOTSTRAP
    else -> Route.WORKSPACE
}

/**
 * A sandbox counts as ready when the engine is attached OR bootstrap
 * finished — device (00:00–00:03): COMPLETE snapshots without a
 * persisted engine evaluated false here, every cold launch fell through
 * BOOTSTRAP → `onDone` → PREFLIGHT, and users had to tap Enter workspace
 * despite permissions + bootstrap being long done.
 */
internal fun bootstrappedFrom(enginePresent: Boolean, phaseComplete: Boolean): Boolean =
    enginePresent || phaseComplete

/**
 * Navigation graph: onboarding -> Linux sandbox bootstrap -> pre-flight
 * home, with Settings as a modal layer above whichever screen is active.
 */
@Composable
fun AppRoot(graph: AppGraph, settings: UserSettings) {
    var mainRoute by rememberSaveable {
        mutableStateOf(
            computeStartRoute(
                permissionsGranted = OnboardingGate
                    .missingRequired(graph.permissionChecker.checkAll())
                    .isEmpty(),
                bootstrapped = bootstrappedFrom(
                    enginePresent = SandboxRuntime.state.value.engine != null,
                    phaseComplete = SandboxRuntime.state.value.phase ==
                        ai.kubedroid.core.sandbox.BootstrapPhase.COMPLETE,
                ),
            ),
        )
    }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var settingsInitialRoute by remember { mutableStateOf(SettingsRoute.HUB) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Device report: a crash is never silent — next launch shows a
    // dismissible banner pointing at Settings → About & Diagnostics.
    var crashBanner by remember { mutableStateOf(CrashLog.pendingBanner(context)) }

    BackHandler(enabled = settingsOpen) { settingsOpen = false }

    // P0-1 (device report): respect the status bar ONCE at the root —
    // statusBarsPadding() pushes the WHOLE app (banner, workspace header,
    // every settings top bar and back button) below the system clock, and
    // consumeWindowInsets(statusBars) then zeroes the inset for every
    // descendant so TopAppBar's own default insets resolve to 0 instead of
    // doubling the pad. The previous code consumed WITHOUT padding, which
    // drew everything under the clock.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .consumeWindowInsets(WindowInsets.statusBars),
    ) {
        crashBanner?.let { _ ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.triangle_alert),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.crash_banner_title),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp),
                    )
                    TextButton(
                        onClick = {
                            settingsInitialRoute = SettingsRoute.ABOUT
                            settingsOpen = true
                            crashBanner = null
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.crash_banner_open),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    IconButton(
                        onClick = {
                            CrashLog.dismissBanner(context)
                            crashBanner = null
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.x),
                            contentDescription = stringResource(R.string.crash_banner_dismiss),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            AppRoutes(
                graph = graph,
                settings = settings,
                settingsOpen = settingsOpen,
                settingsInitialRoute = settingsInitialRoute,
                onCloseSettings = { settingsOpen = false },
                onOpenSettings = { settingsInitialRoute = SettingsRoute.HUB; settingsOpen = true },
                mainRoute = mainRoute,
                onMainRoute = { mainRoute = it },
                scope = scope,
            )
        }
    }
}

@Composable
private fun AppRoutes(
    graph: AppGraph,
    settings: UserSettings,
    settingsOpen: Boolean,
    settingsInitialRoute: SettingsRoute,
    onCloseSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    mainRoute: Route,
    onMainRoute: (Route) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    when {
        settingsOpen -> SettingsScreen(
            onBack = onCloseSettings,
            settingsRepository = graph.settings,
            onSandboxReset = {
                onCloseSettings()
                onMainRoute(Route.BOOTSTRAP)
            },
            onOpenPreflight = {
                onCloseSettings()
                onMainRoute(Route.PREFLIGHT)
            },
            initialRoute = settingsInitialRoute,
        )
        mainRoute == Route.ONBOARDING -> OnboardingScreen(
            checker = graph.permissionChecker,
            onContinue = {
                scope.launch { graph.settings.setOnboardingComplete(true) }
                onMainRoute(Route.BOOTSTRAP)
            },
        )
        mainRoute == Route.BOOTSTRAP -> BootstrapScreen(
            onDone = { onMainRoute(Route.PREFLIGHT) },
        )
        mainRoute == Route.PREFLIGHT -> PreflightScreen(
            checker = graph.permissionChecker,
            systemInfo = graph.systemInfo,
            onOpenAppSettings = onOpenSettings,
            onRestartSetup = { onMainRoute(Route.ONBOARDING) },
            onEnterWorkspace = { onMainRoute(Route.WORKSPACE) },
        )
        mainRoute == Route.WORKSPACE -> WorkspaceScreen(
            onOpenSettings = onOpenSettings,
            onBackToSetup = { onMainRoute(Route.ONBOARDING) },
        )
        else -> Unit
    }
}
