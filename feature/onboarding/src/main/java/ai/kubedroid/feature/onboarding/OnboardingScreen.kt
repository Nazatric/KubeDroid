package ai.kubedroid.feature.onboarding

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ai.kubedroid.core.design.R as DesignR

/**
 * Step 1 of onboarding: one card per permission, requested one at a time,
 * with live device state re-read every time the screen resumes.
 */
@Composable
fun OnboardingScreen(
    checker: PermissionChecker,
    onContinue: () -> Unit,
) {
    val context = LocalContext.current
    var grants by remember { mutableStateOf(checker.checkAll()) }
    var requestError by remember { mutableStateOf<Pair<PermissionKind, String>?>(null) }

    LifecycleResumeEffect(checker) {
        grants = checker.checkAll()
        onPauseOrDispose { }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        grants = checker.checkAll()
        requestError = null
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        grants = checker.checkAll()
        if (result.resultCode == Activity.RESULT_CANCELED) {
            requestError = null
        }
    }

    fun reportFailure(kind: PermissionKind, failure: Throwable, action: String) {
        requestError = kind to "${failure.javaClass.simpleName}: no activity handles $action"
    }

    fun request(kind: PermissionKind) {
        requestError = null
        when (kind) {
            PermissionKind.NOTIFICATIONS -> {
                checker.markNotificationsAsked()
                try {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (e: ActivityNotFoundException) {
                    reportFailure(kind, e, Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            PermissionKind.BATTERY_OPTIMIZATION -> {
                val direct = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}"),
                )
                try {
                    settingsLauncher.launch(direct)
                } catch (directFailure: ActivityNotFoundException) {
                    val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    try {
                        settingsLauncher.launch(fallback)
                    } catch (fallbackFailure: ActivityNotFoundException) {
                        reportFailure(kind, fallbackFailure, fallback.action ?: "battery settings")
                    }
                }
            }
            PermissionKind.OVERLAY -> launchSettingsFor(context, kind, settingsLauncher) {
                reportFailure(kind, it.first, it.second)
            }
        }
    }

    fun openSettingsFor(kind: PermissionKind) {
        requestError = null
        launchSettingsFor(context, kind, settingsLauncher) {
            reportFailure(kind, it.first, it.second)
        }
    }

    val canContinue = OnboardingGate.canContinue(grants)
    val missing = OnboardingGate.missingRequired(grants)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 48.dp, bottom = 32.dp),
    ) {
        item(key = "header") {
            Column {
                Text(
                    text = stringResource(R.string.onboarding_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.onboarding_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(items = PermissionKind.entries.toList(), key = { it.name }) { kind ->
            PermissionCard(
                kind = kind,
                grant = grants.getValue(kind),
                error = requestError?.takeIf { it.first == kind }?.second,
                onRequest = { request(kind) },
                onOpenSettings = { openSettingsFor(kind) },
            )
        }

        item(key = "continue") {
            Column {
                Button(
                    onClick = onContinue,
                    enabled = canContinue,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.continue_button))
                }
                if (!canContinue) {
                    Spacer(Modifier.height(8.dp))
                    val missingLabels = missing.joinToString(", ") { OnboardingGate.labelOf(it) }
                    Text(
                        text = stringResource(R.string.continue_missing, missingLabels),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    kind: PermissionKind,
    grant: Grant,
    error: String?,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val action = OnboardingGate.primaryAction(kind, grant)
    val statusKey = OnboardingGate.statusTextKey(kind, grant)
    val statusColor = when (statusKey) {
        StatusKey.GRANTED -> MaterialTheme.colorScheme.primary
        StatusKey.DENIED -> MaterialTheme.colorScheme.error
        StatusKey.REQUIRED, StatusKey.OPTIONAL -> MaterialTheme.colorScheme.secondary
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    painter = painterResource(iconOf(kind)),
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(titleOf(kind)),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(whyOf(kind)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusGlyph(statusKey = statusKey, color = statusColor)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(statusOf(statusKey)),
                    style = MaterialTheme.typography.labelLarge,
                    color = statusColor,
                )
                Spacer(Modifier.weight(1f))
                when (action) {
                    CardAction.REQUEST -> FilledTonalButton(onClick = onRequest) {
                        Text(stringResource(R.string.action_allow))
                    }
                    CardAction.OPEN_SETTINGS -> OutlinedButton(onClick = onOpenSettings) {
                        Text(stringResource(R.string.action_open_settings))
                    }
                    CardAction.NONE -> Unit
                }
            }

            if (error != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.error_request_failed, error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = onRequest) {
                    Text(stringResource(R.string.action_check_again))
                }
            }
        }
    }
}

@Composable
private fun StatusGlyph(statusKey: StatusKey, color: Color) {
    val icon = when (statusKey) {
        StatusKey.GRANTED -> DesignR.drawable.check
        StatusKey.DENIED -> DesignR.drawable.x
        StatusKey.REQUIRED, StatusKey.OPTIONAL -> DesignR.drawable.circle_dashed
    }
    Icon(
        painter = painterResource(icon),
        contentDescription = null,
        tint = color,
        modifier = Modifier.size(18.dp),
    )
}

/**
 * Builds the exact system settings page for a permission and launches it.
 * Reports (Throwable, action) when the device has no matching activity.
 */
private fun launchSettingsFor(
    context: Context,
    kind: PermissionKind,
    launcher: ActivityResultLauncher<Intent>,
    onFailure: (Pair<Throwable, String>) -> Unit,
) {
    val intent = when (kind) {
        PermissionKind.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        PermissionKind.BATTERY_OPTIMIZATION ->
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        PermissionKind.OVERLAY -> Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
    }
    try {
        launcher.launch(intent)
    } catch (e: ActivityNotFoundException) {
        onFailure(e to (intent.action ?: kind.name))
    }
}

private fun iconOf(kind: PermissionKind): Int = when (kind) {
    PermissionKind.NOTIFICATIONS -> DesignR.drawable.bell
    PermissionKind.BATTERY_OPTIMIZATION -> DesignR.drawable.battery_charging
    PermissionKind.OVERLAY -> DesignR.drawable.picture_in_picture_2
}

private fun titleOf(kind: PermissionKind): Int = when (kind) {
    PermissionKind.NOTIFICATIONS -> R.string.perm_notifications_title
    PermissionKind.BATTERY_OPTIMIZATION -> R.string.perm_battery_title
    PermissionKind.OVERLAY -> R.string.perm_overlay_title
}

private fun whyOf(kind: PermissionKind): Int = when (kind) {
    PermissionKind.NOTIFICATIONS -> R.string.perm_notifications_why
    PermissionKind.BATTERY_OPTIMIZATION -> R.string.perm_battery_why
    PermissionKind.OVERLAY -> R.string.perm_overlay_why
}

private fun statusOf(statusKey: StatusKey): Int = when (statusKey) {
    StatusKey.GRANTED -> R.string.status_granted
    StatusKey.REQUIRED -> R.string.status_required
    StatusKey.OPTIONAL -> R.string.status_optional
    StatusKey.DENIED -> R.string.status_denied
}
