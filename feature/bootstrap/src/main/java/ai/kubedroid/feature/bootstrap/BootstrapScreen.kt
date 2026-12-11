package ai.kubedroid.feature.bootstrap

import ai.kubedroid.core.common.Format
import ai.kubedroid.core.design.theme.KdTerminalStyle
import ai.kubedroid.core.sandbox.BootstrapPhase
import ai.kubedroid.core.sandbox.BootstrapStage
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.core.sandbox.StageStatus
import ai.kubedroid.core.sandbox.StageUiState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.R as SandboxR

/**
 * M2 bootstrap gate: eight resumable stages with wavy byte progress,
 * pause/resume/retry, a toggleable OpenJDK build pack, and a collapsible
 * raw shell drawer bound to the same container as the pipeline.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BootstrapScreen(onDone: () -> Unit) {
    val state by SandboxRuntime.state.collectAsStateWithLifecycle()
    val shellLines by SandboxRuntime.shellLines.collectAsStateWithLifecycle()
    var navigated by remember { mutableStateOf(false) }

    LaunchedEffect(state.phase) {
        if (state.phase == BootstrapPhase.RUNNING && !SandboxRuntime.serviceAttached()) {
            SandboxRuntime.startService()
        }
        if (state.phase == BootstrapPhase.COMPLETE && !navigated) {
            navigated = true
            onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.bootstrap_title)) })
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding(),
        ) {
            Header(state)
            ProgressBlock(state)
            StageList(
                state = state,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
            BuildPackToggle(state)
            Controls(state, onDone)
            ShellDrawer(
                state = state,
                shellLines = shellLines,
            )
        }
    }
}

@Composable
private fun Header(state: ai.kubedroid.core.sandbox.SandboxUiState) {
    val engineLabel = when (state.engine) {
        EngineChoice.SHROOT -> stringResource(R.string.bootstrap_engine_shroot)
        EngineChoice.PROOT -> stringResource(R.string.bootstrap_engine_proot)
        null -> stringResource(R.string.bootstrap_engine_pending)
    }
    val phaseLabel = when (state.phase) {
        BootstrapPhase.IDLE -> stringResource(R.string.bootstrap_phase_idle)
        BootstrapPhase.RUNNING -> stringResource(R.string.bootstrap_phase_running)
        BootstrapPhase.PAUSED -> stringResource(R.string.bootstrap_phase_paused)
        BootstrapPhase.FAILED -> stringResource(R.string.bootstrap_phase_failed)
        BootstrapPhase.COMPLETE -> stringResource(R.string.bootstrap_phase_complete)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = engineLabel,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Text(
            text = phaseLabel,
            style = MaterialTheme.typography.labelMedium,
            color = when (state.phase) {
                BootstrapPhase.FAILED -> MaterialTheme.colorScheme.error
                BootstrapPhase.COMPLETE -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProgressBlock(state: ai.kubedroid.core.sandbox.SandboxUiState) {
    // M4.5: the block stays alive for EVERY running stage — determinate for
    // downloads (bytes + rate) and apt (package count), indeterminate with a
    // live MM:SS timer and a 3-line output preview for everything else.
    val active = state.activeStage ?: return
    if (state.phase != BootstrapPhase.RUNNING) return
    val stageState = state.stageState(active)
    val determinate = state.activeHasDeterminateProgress

    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.phase, active) {
        while (state.phase == BootstrapPhase.RUNNING) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val elapsed = stageState.startedAtMs?.let { Format.clock(now - it) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        if (determinate) {
            LinearWavyProgressIndicator(
                progress = { state.activeProgress },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = progressText(state),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (elapsed != null) {
                Text(
                    text = elapsed,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (stageState.preview.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            for (line in stageState.preview) {
                Text(
                    text = line,
                    style = KdTerminalStyle.copy(fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** "12.3 MB / 50.0 MB · 8.4 MB/s" | "12 / 40 packages · unpacking" | "". */
private fun progressText(state: ai.kubedroid.core.sandbox.SandboxUiState): String {
    val total = state.activeBytesTotal
    if (total != null && total > 0) {
        val rate = state.activeBytesRate
        val rateSuffix = if (rate != null && rate > 0) " · ${Format.rate(rate)}" else ""
        return "${Format.bytes(state.activeBytesCurrent ?: 0L)} / ${Format.bytes(total)}$rateSuffix"
    }
    return state.activeProgressLabel.orEmpty()
}

@Composable
private fun StageList(
    state: ai.kubedroid.core.sandbox.SandboxUiState,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        state = rememberLazyListState(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = 8.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(state.stages, key = { it.stage.id }) { stageState ->
            StageRow(stageState)
        }
    }
}

@Composable
private fun StageRow(stageState: StageUiState) {
    val title = when (stageState.stage) {
        BootstrapStage.KERNEL_PROBE -> stringResource(SandboxR.string.sandbox_stage_kernel_probe)
        BootstrapStage.ENGINE_SETUP -> stringResource(SandboxR.string.sandbox_stage_engine_setup)
        BootstrapStage.ROOTFS -> stringResource(SandboxR.string.sandbox_stage_rootfs)
        BootstrapStage.TOOLSET -> stringResource(SandboxR.string.sandbox_stage_toolset)
        BootstrapStage.AGENTS -> stringResource(SandboxR.string.sandbox_stage_agents)
        BootstrapStage.SKILL -> stringResource(SandboxR.string.sandbox_stage_skill)
        BootstrapStage.DESKTOP -> stringResource(SandboxR.string.sandbox_stage_desktop)
        BootstrapStage.SELFTEST -> stringResource(SandboxR.string.sandbox_stage_selftest)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        StageStatusIcon(stageState.status)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = when (stageState.status) {
                    StageStatus.FAILED -> MaterialTheme.colorScheme.error
                    StageStatus.DONE -> MaterialTheme.colorScheme.onSurface
                    StageStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            val secondary = stageState.error ?: stageState.detail
            if (!secondary.isNullOrBlank()) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (stageState.status == StageStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun StageStatusIcon(status: StageStatus) {
    val (resource, tint) = when (status) {
        StageStatus.DONE -> DesignR.drawable.check to MaterialTheme.colorScheme.primary
        StageStatus.FAILED -> DesignR.drawable.triangle_alert to MaterialTheme.colorScheme.error
        StageStatus.PAUSED -> DesignR.drawable.pause to MaterialTheme.colorScheme.onSurfaceVariant
        StageStatus.RUNNING -> null to MaterialTheme.colorScheme.primary
        StageStatus.PENDING -> DesignR.drawable.circle_dashed to MaterialTheme.colorScheme.outline
    }
    if (resource == null) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
        )
    } else {
        Icon(
            painter = painterResource(resource),
            contentDescription = status.name,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun BuildPackToggle(state: ai.kubedroid.core.sandbox.SandboxUiState) {
    val toolsetStatus = state.stageState(BootstrapStage.TOOLSET).status
    if (toolsetStatus != StageStatus.PENDING) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.bootstrap_build_pack),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.bootstrap_build_pack_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = state.buildPackEnabled,
            onCheckedChange = { SandboxRuntime.setBuildPack(it) },
        )
    }
}

@Composable
private fun Controls(
    state: ai.kubedroid.core.sandbox.SandboxUiState,
    onDone: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (state.phase) {
            BootstrapPhase.IDLE -> FilledTonalButton(
                onClick = { SandboxRuntime.start() },
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.play),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.bootstrap_start))
            }
            BootstrapPhase.RUNNING -> OutlinedButton(
                onClick = { SandboxRuntime.pause() },
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.pause),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.bootstrap_pause))
            }
            BootstrapPhase.PAUSED -> Button(
                onClick = { SandboxRuntime.resume() },
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.play),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.bootstrap_resume))
            }
            BootstrapPhase.FAILED -> {
                val context = LocalContext.current
                var copied by remember { mutableStateOf(false) }
                LaunchedEffect(copied) {
                    if (copied) {
                        delay(2_000)
                        copied = false
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { SandboxRuntime.retry() },
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.refresh_cw),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.bootstrap_retry))
                    }
                    OutlinedButton(
                        onClick = {
                            val clipboard =
                                context.getSystemService(android.content.ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(
                                android.content.ClipData.newPlainText(
                                    "KubeDroid bootstrap error",
                                    state.error.orEmpty(),
                                ),
                            )
                            copied = true
                        },
                        enabled = !state.error.isNullOrBlank(),
                    ) {
                        Text(
                            stringResource(
                                if (copied) R.string.bootstrap_copy_done
                                else R.string.bootstrap_copy_error,
                            ),
                        )
                    }
                }
            }
            BootstrapPhase.COMPLETE -> Button(onClick = onDone) {
                Text(stringResource(R.string.bootstrap_continue))
            }
        }
    }
}

@Composable
private fun ShellDrawer(
    state: ai.kubedroid.core.sandbox.SandboxUiState,
    shellLines: List<ai.kubedroid.core.sandbox.ShellLine>,
) {
    val rootfsReady = state.stageState(BootstrapStage.ROOTFS).status == StageStatus.DONE
    var command by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(shellLines.size) {
        if (shellLines.isNotEmpty()) {
            listState.animateScrollToItem(shellLines.lastIndex)
        }
    }

    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { SandboxRuntime.setShellOpen(!state.shellOpen) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(DesignR.drawable.terminal),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.bootstrap_shell_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painter = painterResource(DesignR.drawable.chevron_down),
                contentDescription = null,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = if (state.shellOpen) 180f else 0f },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.shellOpen) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                items(shellLines, key = { it.id }) { line ->
                    Text(
                        text = line.text,
                        style = KdTerminalStyle.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = rootfsReady,
                    label = { Text(stringResource(R.string.bootstrap_shell_input)) },
                    textStyle = KdTerminalStyle,
                )
                IconButton(
                    onClick = {
                        val trimmed = command.trim()
                        if (trimmed.isNotEmpty()) {
                            SandboxRuntime.runShell(trimmed)
                            command = ""
                        }
                    },
                    enabled = rootfsReady && command.isNotBlank(),
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.terminal),
                        contentDescription = stringResource(R.string.bootstrap_shell_run),
                    )
                }
            }
            if (!rootfsReady) {
                Text(
                    text = stringResource(R.string.bootstrap_shell_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            }
        }
    }
}
