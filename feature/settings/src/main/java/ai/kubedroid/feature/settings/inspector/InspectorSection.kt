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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.feature.settings.R as SettingsR
import ai.kubedroid.core.design.R as DesignR
import com.mikepenz.markdown.m3.Markdown

/**
 * Settings → Live AI Ecosystem Inspector: three tabs over the real sandbox
 * (MCP servers with live JSON-RPC probes, skills with frontmatter parsing,
 * package inventory + storage with snapshot/reset). Hosted as one item in
 * the Settings LazyColumn.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InspectorSection(
    vm: InspectorViewModel,
    onSandboxReset: () -> Unit,
    onPreviewApk: (String) -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var snapshotConfirm by remember { mutableStateOf(false) }
    var resetConfirm by remember { mutableStateOf(false) }

    SectionLabel(stringResource(SettingsR.string.inspector_section))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        InspectorTab.entries.forEach { tab ->
            FilterChip(
                selected = state.tab == tab,
                onClick = { vm.selectTab(tab) },
                label = {
                    Text(
                        text = when (tab) {
                            InspectorTab.MCP -> stringResource(SettingsR.string.inspector_tab_mcp)
                            InspectorTab.SKILLS -> stringResource(SettingsR.string.inspector_tab_skills)
                            InspectorTab.STORAGE -> stringResource(SettingsR.string.inspector_tab_storage)
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
            )
        }
    }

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

    Spacer(Modifier.height(6.dp))
    when (state.tab) {
        InspectorTab.MCP -> McpTab(state, vm)
        InspectorTab.SKILLS -> SkillsTab(state, vm)
        InspectorTab.STORAGE -> StorageTab(
            state,
            vm,
            onSnapshot = { snapshotConfirm = true },
            onReset = { resetConfirm = true },
            onPreviewApk = onPreviewApk,
        )
    }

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

    if (snapshotConfirm) {
        AlertDialog(
            onDismissRequest = { snapshotConfirm = false },
            title = { Text(stringResource(SettingsR.string.inspector_snapshot_title)) },
            text = { Text(stringResource(SettingsR.string.inspector_snapshot_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        snapshotConfirm = false
                        vm.createSnapshot()
                    },
                ) { Text(stringResource(SettingsR.string.inspector_snapshot_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { snapshotConfirm = false }) {
                    Text(stringResource(SettingsR.string.inspector_cancel))
                }
            },
        )
    }

    if (resetConfirm) {
        AlertDialog(
            onDismissRequest = { resetConfirm = false },
            title = { Text(stringResource(SettingsR.string.inspector_reset_title)) },
            text = { Text(stringResource(SettingsR.string.inspector_reset_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        resetConfirm = false
                        vm.resetSandbox(onDone = onSandboxReset)
                    },
                ) { Text(stringResource(SettingsR.string.inspector_reset_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { resetConfirm = false }) {
                    Text(stringResource(SettingsR.string.inspector_cancel))
                }
            },
        )
    }
}

@Composable
private fun LaunchedMessageClear(vm: InspectorViewModel) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4_000)
        vm.consumeMessage()
    }
}

// ------------------------------------------------------------------- MCP tab

@Composable
private fun McpTab(state: InspectorUiState, vm: InspectorViewModel) {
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
private fun SkillsTab(state: InspectorUiState, vm: InspectorViewModel) {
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
        AlertDialog(
            onDismissRequest = { openSkill = null },
            title = { Text(skill.name) },
            text = {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .height(360.dp),
                ) {
                    Markdown(
                        content = skill.markdown ?: "",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { openSkill = null }) {
                    Text(stringResource(SettingsR.string.inspector_close))
                }
            },
        )
    }
}

// ------------------------------------------------------------- Storage tab

@Composable
private fun StorageTab(
    state: InspectorUiState,
    vm: InspectorViewModel,
    onSnapshot: () -> Unit,
    onReset: () -> Unit,
    onPreviewApk: (String) -> Unit,
) {
    if (!state.bootstrapped) {
        EmptyHint(stringResource(SettingsR.string.inspector_not_bootstrapped))
        return
    }
    val installLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.apkInstall(uri) }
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
        InventoryGroup(stringResource(SettingsR.string.inspector_apt), inv.apt)
        InventoryGroup(stringResource(SettingsR.string.inspector_npm), inv.npm)
        InventoryGroup(stringResource(SettingsR.string.inspector_pip), inv.pip)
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
        state.apksError != null -> Text(
            text = state.apksError,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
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
