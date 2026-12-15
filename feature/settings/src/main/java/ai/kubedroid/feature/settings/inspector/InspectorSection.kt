package ai.kubedroid.feature.settings.inspector

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings as AndroidSettings
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.feature.settings.R as SettingsR
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.data.WorkspaceFolderStore
import ai.kubedroid.core.data.hostPathFromTreeUri
import ai.kubedroid.core.sandbox.SandboxRuntime
import com.mikepenz.markdown.m3.Markdown

@Composable
private fun LaunchedMessageClear(vm: InspectorViewModel) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4_000)
        vm.consumeMessage()
    }
}


// ---------------------------------------------------------------- APKs tab

/** Installed sandboxed APKs + Install APK picker (Settings → Sandboxed APKs). */
@Composable
fun ApksTab(
    state: InspectorUiState,
    vm: InspectorViewModel,
    onPreviewApk: (String) -> Unit,
) {
    if (!state.bootstrapped) {
        EmptyHint(stringResource(SettingsR.string.inspector_not_bootstrapped))
        return
    }
    val installLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.apkInstall(uri) }
    var showClone by remember { mutableStateOf(false) }
    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(SettingsR.string.inspector_apks_title),
            style = MaterialTheme.typography.labelMedium,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { installLauncher.launch(arrayOf("application/vnd.android.package-archive")) },
                enabled = !state.actionBusy,
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.plus),
                    contentDescription = stringResource(SettingsR.string.inspector_apk_install),
                    modifier = Modifier.size(18.dp),
                )
            }
            // Clone Installed Phone App → /workspace/apks + isolated install.
            IconButton(
                onClick = { showClone = true },
                enabled = !state.actionBusy,
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.copy),
                    contentDescription = stringResource(SettingsR.string.inspector_clone_apk),
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = vm::refreshApks, enabled = !state.apksLoading) {
                Icon(
                    painter = painterResource(DesignR.drawable.refresh_cw),
                    contentDescription = stringResource(SettingsR.string.inspector_refresh),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
    when {
        state.apksLoading -> LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        )
        state.apksError != null -> ApkErrorCard(
            message = state.apksError,
            onRetry = vm::refreshApks,
        )
        state.apks.isEmpty() -> Text(
            text = stringResource(SettingsR.string.inspector_apks_empty),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    state.apks.forEach { apk ->
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = buildString {
                        append(apk.label)
                        append(" · ")
                        append(apk.packageName)
                        apk.versionName?.let { append(" $it") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { onPreviewApk(apk.packageName) },
                    enabled = !state.actionBusy,
                ) { Text(stringResource(SettingsR.string.inspector_apk_preview)) }
                TextButton(
                    onClick = { vm.apkClearData(apk.packageName) },
                    enabled = !state.actionBusy,
                ) { Text(stringResource(SettingsR.string.inspector_apk_clear)) }
                TextButton(
                    onClick = { vm.apkUninstall(apk.packageName) },
                    enabled = !state.actionBusy,
                ) {
                    Text(
                        text = stringResource(SettingsR.string.inspector_apk_uninstall),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    // Auto-discovered APKs in the guest /workspace (AI-built or
    // cloned): install any of them into the sandbox in one tap.
    if (state.workspaceApks.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(
                SettingsR.string.inspector_workspace_apks,
                state.workspaceApks.size,
            ),
            style = MaterialTheme.typography.labelMedium,
        )
        state.workspaceApks.forEach { rel ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = rel,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                TextButton(
                    onClick = { vm.apkInstallWorkspace(rel) },
                    enabled = !state.actionBusy,
                ) { Text(stringResource(SettingsR.string.inspector_install)) }
            }
        }
    }

    // Clone Installed Phone App: pick any phone app; its base APK is
    // copied to /workspace/apks AND installed in NewBlackbox.
    if (showClone) {
        val localContext = LocalContext.current
        val pm = localContext.packageManager
        val phoneApps = remember {
            pm.getInstalledApplications(android.content.pm.PackageManager.GET_META_DATA)
                .filter { !it.sourceDir.isNullOrEmpty() }
                .filter { it.packageName != localContext.packageName }
                .filter { !it.packageName.startsWith("top.niunaijun.blackbox") }
                .map { app ->
                    Triple(
                        app.packageName,
                        pm.getApplicationLabel(app).toString(),
                        app.sourceDir!!,
                    )
                }
                .sortedBy { it.second.lowercase() }
        }
        AlertDialog(
            onDismissRequest = { showClone = false },
            title = { Text(stringResource(SettingsR.string.inspector_clone_title)) },
            text = {
                // Virtualized: a phone can carry hundreds of apps.
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    item {
                        Text(
                            text = stringResource(SettingsR.string.inspector_clone_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    items(phoneApps) { (pkg, label, sourceDir) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showClone = false
                                    vm.apkClone(sourceDir, pkg)
                                }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(
                                    text = pkg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                painter = painterResource(DesignR.drawable.chevron_right),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showClone = false }) {
                    Text(stringResource(SettingsR.string.inspector_cancel))
                }
            },
        )
    }
}

/**
 * Diagnostic card for a failed APK enumeration (device A4): the raw
 * `e.message` (e.g. `top.niunaijun.blackbox.BlackBoxCore`) used to print
 * as if it were an APK row. Now it is a real error surface: what broke,
 * why it usually happens, and a Retry.
 */
@Composable
private fun ApkErrorCard(message: String, onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(DesignR.drawable.triangle_alert),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(SettingsR.string.inspector_apks_error_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(SettingsR.string.inspector_apks_error_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onRetry) {
                Text(stringResource(SettingsR.string.action_retry))
            }
        }
    }
}

// ------------------------------------------------------- shared page bits

/** actionMessage / actionError toasts with auto-clear (every sub-page). */
@Composable
fun InspectorActionMessages(vm: InspectorViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    state.actionMessage?.let { msg ->
        Text(
            text = msg,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )
        LaunchedMessageClear(vm)
    }
    state.actionError?.let { err ->
        Text(
            text = err,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp),
        )
        LaunchedMessageClear(vm)
    }
}

/** View-config dialog for one MCP entry (Settings → Extensions & MCPs). */
@Composable
fun InspectorConfigDialog(vm: InspectorViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    state.configText?.let { (source, text) ->
        AlertDialog(
            onDismissRequest = vm::closeConfig,
            title = {
                Text(
                    stringResource(
                        if (source == McpSource.OPENCODE) {
                            SettingsR.string.inspector_config_opencode
                        } else {
                            SettingsR.string.inspector_config_claude
                        },
                    ),
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .height(320.dp),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 200,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = vm::closeConfig) {
                    Text(stringResource(SettingsR.string.inspector_close))
                }
            },
        )
    }
}

/** Snapshot / Reset-Sandbox confirmation dialogs (Settings → Sandbox & Tools). */
@Composable
fun InspectorSnapshotResetDialogs(
    vm: InspectorViewModel,
    snapshotConfirm: Boolean,
    resetConfirm: Boolean,
    onDismissSnapshot: () -> Unit,
    onDismissReset: () -> Unit,
    onResetDone: () -> Unit,
) {
    if (snapshotConfirm) {
        AlertDialog(
            onDismissRequest = onDismissSnapshot,
            title = { Text(stringResource(SettingsR.string.inspector_snapshot_title)) },
            text = { Text(stringResource(SettingsR.string.inspector_snapshot_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDismissSnapshot()
                        vm.createSnapshot()
                    },
                ) { Text(stringResource(SettingsR.string.inspector_snapshot_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = onDismissSnapshot) {
                    Text(stringResource(SettingsR.string.inspector_cancel))
                }
            },
        )
    }
    if (resetConfirm) {
        AlertDialog(
            onDismissRequest = onDismissReset,
            title = { Text(stringResource(SettingsR.string.inspector_reset_title)) },
            text = { Text(stringResource(SettingsR.string.inspector_reset_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDismissReset()
                        vm.resetSandbox(onDone = onResetDone)
                    },
                ) { Text(stringResource(SettingsR.string.inspector_reset_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = onDismissReset) {
                    Text(stringResource(SettingsR.string.inspector_cancel))
                }
            },
        )
    }
}

// ------------------------------------------------------------------- MCP tab

@Composable
fun McpTab(state: InspectorUiState, vm: InspectorViewModel) {
    if (!state.bootstrapped) {
        EmptyHint(stringResource(SettingsR.string.inspector_not_bootstrapped))
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(SettingsR.string.inspector_mcp_count, state.mcpRows.size),
            style = MaterialTheme.typography.labelMedium,
        )
        Row {
            IconButton(onClick = vm::probeAll, enabled = !state.mcpScanning) {
                Icon(
                    painter = painterResource(DesignR.drawable.refresh_cw),
                    contentDescription = stringResource(SettingsR.string.inspector_retest_all),
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = vm::refreshMcp, enabled = !state.mcpScanning) {
                Icon(
                    painter = painterResource(DesignR.drawable.terminal),
                    contentDescription = stringResource(SettingsR.string.inspector_rescan),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
    if (state.mcpScanning) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
    }
    state.mcpScanError?.let {
        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
    if (!state.mcpScanning && state.mcpRows.isEmpty() && state.mcpScanError == null) {
        EmptyHint(stringResource(SettingsR.string.inspector_mcp_empty))
    }
    state.mcpRows.forEach { row ->
        McpRow(row, vm)
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    }
}

@Composable
private fun McpRow(row: McpRowState, vm: InspectorViewModel) {
    val entry = row.entry
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { vm.toggleExpanded(entry.name) },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.name, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(6.dp))
                    SourceBadge(entry.source)
                }
                ProbeStatus(row.probe)
            }
            Icon(
                painter = painterResource(
                    if (row.expanded) DesignR.drawable.chevron_up else DesignR.drawable.chevron_down,
                ),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
        when (val probe = row.probe) {
            is ProbeUi.Broken -> Text(
                text = probe.error,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = if (row.expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            is ProbeUi.Working -> if (row.expanded && probe.tools.isNotEmpty()) {
                Column(modifier = Modifier.padding(start = 8.dp, top = 4.dp)) {
                    probe.tools.forEach { tool ->
                        Text(
                            text = "• $tool",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            else -> Unit
        }
        if (row.expanded) {
            Row(modifier = Modifier.padding(top = 2.dp)) {
                TextButton(onClick = { vm.probe(entry.name) }) {
                    Text(stringResource(SettingsR.string.inspector_retest))
                }
                TextButton(onClick = { vm.viewConfig(entry.source) }) {
                    Text(stringResource(SettingsR.string.inspector_view_config))
                }
                TextButton(onClick = { vm.removeServer(entry.name) }) {
                    Text(
                        text = stringResource(SettingsR.string.inspector_remove),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProbeStatus(probe: ProbeUi) {
    val (text, color) = when (probe) {
        ProbeUi.Idle -> stringResource(SettingsR.string.inspector_status_idle) to
            MaterialTheme.colorScheme.onSurfaceVariant
        ProbeUi.Loading -> stringResource(SettingsR.string.inspector_status_probing) to
            MaterialTheme.colorScheme.onSurfaceVariant
        is ProbeUi.Working -> {
            val tools = probe.tools.size
            val base = stringResource(SettingsR.string.inspector_status_working, tools, probe.latencyMs)
            base to MaterialTheme.colorScheme.primary
        }
        is ProbeUi.Broken -> stringResource(SettingsR.string.inspector_status_broken) to
            MaterialTheme.colorScheme.error
    }
    Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
}

@Composable
private fun SourceBadge(source: McpSource) {
    val label = stringResource(
        if (source == McpSource.OPENCODE) SettingsR.string.inspector_source_opencode
        else SettingsR.string.inspector_source_claude,
    )
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

// --------------------------------------------------------------- Skills tab

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun SkillsTab(state: InspectorUiState, vm: InspectorViewModel) {
    var openSkill by remember { mutableStateOf<SkillRow?>(null) }
    if (!state.bootstrapped) {
        EmptyHint(stringResource(SettingsR.string.inspector_not_bootstrapped))
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(SettingsR.string.inspector_skills_count, state.skills.size),
            style = MaterialTheme.typography.labelMedium,
        )
        IconButton(onClick = vm::refreshSkills, enabled = !state.skillsLoading) {
            Icon(
                painter = painterResource(DesignR.drawable.refresh_cw),
                contentDescription = stringResource(SettingsR.string.inspector_refresh),
                modifier = Modifier.size(18.dp),
            )
        }
    }
    if (state.skillsLoading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
    }
    state.skillsError?.let {
        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
    if (!state.skillsLoading && state.skills.isEmpty() && state.skillsError == null) {
        EmptyHint(stringResource(SettingsR.string.inspector_skills_empty))
    }
    state.skills.forEach { skill ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = skill.markdown != null) { openSkill = skill }
                .padding(vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(skill.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                skill.version?.let { v ->
                    Text(
                        text = "v$v",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            skill.description?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (skill.brokenLink) {
                Text(
                    text = stringResource(SettingsR.string.inspector_skill_broken),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (skill.malformed) {
                Text(
                    text = stringResource(
                        SettingsR.string.inspector_skill_malformed,
                        skill.error ?: "invalid",
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
    }

    openSkill?.let { skill ->
        // Device A6: a full-height sheet with a chip header (name /
        // version / source) instead of a cramped plain AlertDialog.
        ModalBottomSheet(
            onDismissRequest = { openSkill = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SkillChip(skill.name, emphasized = true)
                        skill.version?.let { SkillChip("v$it") }
                        skill.source?.let { src -> SkillChip(src) }
                    }
                    IconButton(onClick = { openSkill = null }) {
                        Icon(
                            painter = painterResource(DesignR.drawable.x),
                            contentDescription = stringResource(SettingsR.string.inspector_close),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                skill.description?.let { desc ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider()
                Spacer(Modifier.height(10.dp))
                Markdown(
                    content = skill.markdown ?: "",
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 560.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        }
    }
}

/** Small pill for the skill viewer header (name / version / source). */
@Composable
private fun SkillChip(label: String, emphasized: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (emphasized) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (emphasized) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

// ------------------------------------------------------------- Storage tab

/**
 * Phase C2 — Settings -> Sandbox & Tools -> Workspace Folder.
 * Default: isolated `/workspace` (zero /sdcard). Optional
 * `MANAGE_EXTERNAL_STORAGE` + folder pick bind ONLY that folder into
 * `/workspace/project`; one tap switches back to the isolated sandbox.
 */
@Composable
private fun WorkspaceFolderSection() {
    if (Build.VERSION.SDK_INT < 30) return
    val context = LocalContext.current
    val store = remember { WorkspaceFolderStore(context) }
    var hostPath by remember { mutableStateOf(store.hostPath) }
    var allFiles by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LaunchedEffect(Unit) {
        // Re-apply a persisted bind for this process (idempotent).
        SandboxRuntime.setWorkspaceBind(store.hostPath)
    }

    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        allFiles = Environment.isExternalStorageManager()
    }
    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val path = hostPathFromTreeUri(uri.toString())
            if (path != null) {
                store.hostPath = path
                SandboxRuntime.setWorkspaceBind(path)
                hostPath = path
            }
        }
    }

    Text(
        text = stringResource(SettingsR.string.workspace_folder_header),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
    )
    Text(
        text = if (hostPath != null) {
            // P0-7: subtitle leads with the mount target + folder name.
            stringResource(
                SettingsR.string.workspace_folder_bound,
                hostPath!!.substringAfterLast('/'),
            )
        } else {
            stringResource(SettingsR.string.workspace_folder_isolated)
        },
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    if (!allFiles) {
        // P0-7: explain BEFORE prompting — why folders may be missing
        // from the picker and what to do about it (Download/MyProject).
        Text(
            text = stringResource(SettingsR.string.workspace_folder_explain),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        TextButton(
            onClick = {
                val intent = Intent(
                    AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
                allFilesLauncher.launch(intent)
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(SettingsR.string.workspace_folder_allow))
        }
    }
    TextButton(
        onClick = { treeLauncher.launch(null) },
        enabled = allFiles,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(SettingsR.string.workspace_folder_pick))
    }
    if (hostPath != null) {
        TextButton(
            onClick = {
                store.clear()
                SandboxRuntime.setWorkspaceBind(null)
                hostPath = null
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(SettingsR.string.workspace_folder_restore),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    Text(
        text = stringResource(SettingsR.string.workspace_folder_note),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.outline,
    )
}

@Composable
fun StorageTab(
    state: InspectorUiState,
    vm: InspectorViewModel,
    onSnapshot: () -> Unit,
    onReset: () -> Unit,
) {
    if (!state.bootstrapped) {
        EmptyHint(stringResource(SettingsR.string.inspector_not_bootstrapped))
        return
    }
    WorkspaceFolderSection()
    // Xiaomi/HyperOS: Auto-start + unrestricted battery are the two
    // settings that silently kill background sessions — one tap each.
    val localContext = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val autostart = Intent().setComponent(
                    ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity",
                    ),
                )
                val battery = Intent(
                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + localContext.packageName),
                )
                runCatching { localContext.startActivity(autostart) }
                    .onFailure { runCatching { localContext.startActivity(battery) } }
            }
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(SettingsR.string.inspector_xiaomi),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = painterResource(DesignR.drawable.chevron_right),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(SettingsR.string.inspector_storage_title),
            style = MaterialTheme.typography.labelMedium,
        )
        IconButton(onClick = { vm.refreshTools(); vm.refreshStorage() }, enabled = !state.inventoryLoading) {
            Icon(
                painter = painterResource(DesignR.drawable.refresh_cw),
                contentDescription = stringResource(SettingsR.string.inspector_refresh),
                modifier = Modifier.size(18.dp),
            )
        }
    }
    if (state.inventoryLoading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
    }
    state.inventoryError?.let {
        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
    state.inventory?.let { inv ->
        // Device A6: never a wall of 80 `lib*` lines. One collapsible
        // "Installed Packages" section (closed by default) with live
        // search and a "Show system libraries" toggle that hides the
        // noisy lib* system dependencies unless asked for.
        var packagesOpen by remember { mutableStateOf(false) }
        var packageQuery by remember { mutableStateOf("") }
        var showSystemLibs by remember { mutableStateOf(false) }

        val total = inv.apt.size + inv.npm.size + inv.pip.size
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { packagesOpen = !packagesOpen }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(SettingsR.string.inspector_packages_title, total),
                style = MaterialTheme.typography.labelMedium,
            )
            Icon(
                painter = painterResource(
                    if (packagesOpen) DesignR.drawable.chevron_up
                    else DesignR.drawable.chevron_down,
                ),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (packagesOpen) {
            OutlinedTextField(
                value = packageQuery,
                onValueChange = { packageQuery = it },
                singleLine = true,
                placeholder = { Text(stringResource(SettingsR.string.inspector_packages_search)) },
                textStyle = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            FilterChip(
                selected = showSystemLibs,
                onClick = { showSystemLibs = !showSystemLibs },
                label = { Text(stringResource(SettingsR.string.inspector_packages_system)) },
            )
            Spacer(Modifier.height(4.dp))

            val needle = packageQuery.trim().lowercase()
            fun List<String>.visible(): List<String> = filter { name ->
                val isSystemLib = name.startsWith("lib")
                (showSystemLibs || !isSystemLib) &&
                    (needle.isEmpty() || name.lowercase().contains(needle))
            }
            val apt = inv.apt.visible()
            val npm = inv.npm.visible()
            val pip = inv.pip.visible()
            if (apt.isEmpty() && npm.isEmpty() && pip.isEmpty()) {
                Text(
                    text = stringResource(SettingsR.string.inspector_packages_nomatch),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            InventoryGroup(stringResource(SettingsR.string.inspector_apt), apt)
            InventoryGroup(stringResource(SettingsR.string.inspector_npm), npm)
            InventoryGroup(stringResource(SettingsR.string.inspector_pip), pip)
        }
    }

    Spacer(Modifier.height(8.dp))
    Text(
        text = stringResource(SettingsR.string.inspector_disk),
        style = MaterialTheme.typography.labelMedium,
    )
    if (state.storageLoading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
    }
    state.storage.forEach { item ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(item.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = humanBytes(item.bytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Spacer(Modifier.height(6.dp))
    TextButton(
        onClick = vm::clearDownloads,
        enabled = !state.actionBusy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(SettingsR.string.inspector_clear_downloads))
    }

    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onSnapshot, enabled = !state.actionBusy) {
            Text(stringResource(SettingsR.string.inspector_snapshot_button))
        }
        TextButton(onClick = onReset, enabled = !state.actionBusy) {
            Text(
                text = stringResource(SettingsR.string.inspector_reset_button),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    if (state.actionBusy) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
    }
}

@Composable
private fun InventoryGroup(title: String, items: List<String>) {
    if (items.isEmpty()) return
    val shown = items.take(40)
    Text(
        text = stringResource(SettingsR.string.inspector_inventory_group, title, items.size),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
    shown.forEach { line ->
        Text(line, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (items.size > shown.size) {
        Text(
            text = stringResource(SettingsR.string.inspector_inventory_more, items.size - shown.size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 6.dp),
    )
}

internal fun humanBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
