package ai.kubedroid.feature.onboarding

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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ai.kubedroid.core.design.R as DesignR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The M1 home screen: live device facts, permission verdict and the kernel's
 * engine eligibility — everything re-read from the device on every visit.
 */
@Composable
fun PreflightScreen(
    checker: PermissionChecker,
    systemInfo: SystemInfoProvider,
    onOpenAppSettings: () -> Unit,
    onRestartSetup: () -> Unit,
    onEnterWorkspace: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var facts by remember { mutableStateOf<SystemFacts?>(null) }
    var grants by remember { mutableStateOf(checker.checkAll()) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        refreshing = true
        refreshError = null
        try {
            grants = checker.checkAll()
            val collected = withContext(Dispatchers.IO) {
                systemInfo.collect(context.packageName)
            }
            facts = collected
        } catch (e: Exception) {
            refreshError = "${e.javaClass.simpleName}: ${e.message ?: "unknown failure"}"
        } finally {
            refreshing = false
        }
    }

    LifecycleResumeEffect(systemInfo, checker) {
        scope.launch { refresh() }
        onPauseOrDispose { }
    }

    val currentFacts = facts
    val verdict = currentFacts?.let { PreflightLogic.verdict(grants, it.kernelRelease) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.preflight_title)) },
                actions = {
                    IconButton(onClick = onOpenAppSettings) {
                        Icon(
                            painter = painterResource(DesignR.drawable.settings),
                            contentDescription = stringResource(R.string.action_settings),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "subtitle") {
                Text(
                    text = stringResource(R.string.preflight_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (refreshError != null) {
                item(key = "error") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                text = stringResource(
                                    R.string.preflight_error,
                                    refreshError ?: "",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { scope.launch { refresh() } }) {
                                Text(stringResource(R.string.preflight_recheck))
                            }
                        }
                    }
                }
            }

            if (verdict != null) {
                item(key = "verdict") {
                    VerdictCard(
                        verdict = verdict,
                        onRestartSetup = onRestartSetup,
                    )
                }

                items(
                    items = PreflightLogic.rows(currentFacts),
                    key = { "fact-${it.label}" },
                ) { row ->
                    FactRowView(row)
                }

                item(key = "fact-overlay") {
                    FactRowView(
                        FactRow(
                            label = "Overlay",
                            value = if (verdict.overlayGranted) "granted" else "not granted",
                        ),
                    )
                }
            }

            item(key = "enter-workspace") {
                if (verdict?.ready == true) {
                    Button(
                        onClick = onEnterWorkspace,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.preflight_enter_workspace))
                    }
                }
            }
            item(key = "recheck") {
                Button(
                    onClick = { scope.launch { refresh() } },
                    enabled = !refreshing && currentFacts != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (refreshing) {
                            stringResource(R.string.preflight_checking)
                        } else {
                            stringResource(R.string.preflight_recheck)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun VerdictCard(verdict: PreflightVerdict, onRestartSetup: () -> Unit) {
    val ready = verdict.ready
    val accent = if (ready) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondary
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(
                        if (ready) DesignR.drawable.shield_check else DesignR.drawable.info,
                    ),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (ready) {
                        stringResource(R.string.preflight_ready)
                    } else {
                        stringResource(
                            R.string.preflight_missing,
                            verdict.missingLabels.joinToString(", "),
                        )
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = verdict.engineNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!ready) {
                Spacer(Modifier.height(10.dp))
                Button(onClick = onRestartSetup) {
                    Text(stringResource(R.string.preflight_restart_setup))
                }
            }
        }
    }
}

@Composable
private fun FactRowView(row: FactRow) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = row.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(108.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = row.value,
            style = ai.kubedroid.core.design.theme.KdTerminalStyle,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
