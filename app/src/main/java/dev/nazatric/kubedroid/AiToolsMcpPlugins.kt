package dev.nazatric.kubedroid

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable

private enum class ServerKind { WEB, COMMAND }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun McpPluginList(
    servers: List<McpServerConfig>,
    onChanged: (List<McpServerConfig>) -> Unit,
    phoneTools: PhoneToolsPreferences,
    onPhoneToolsChanged: (PhoneToolsPreferences.() -> PhoneToolsPreferences) -> Unit,
    onTestAlert: () -> Unit,
) {
    val colors = WorkspaceThemeColors
    var showAdd by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(ServerKind.WEB) }
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var args by remember { mutableStateOf("") }
    val toolRows = listOf(
        Triple("Alerts", "Ping me when AI finishes", WorkspaceIcons.WarningCircle),
        Triple("Workspace files", "Read and list project files", WorkspaceIcons.FolderSimple),
        Triple("Device info", "Android version and battery", WorkspaceIcons.Monitor),
        Triple("Clipboard", "Read and copy text", WorkspaceIcons.Copy),
        Triple("Desktop control", "Check and open Linux apps", WorkspaceIcons.Monitor),
    )
    LazyColumn(
        Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Phone Tools", Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text(if (phoneTools.enabled) "On" else "Off", color = if (phoneTools.enabled) colors.success else colors.textMuted)
                Spacer(Modifier.size(8.dp))
                Switch(checked = phoneTools.enabled, onCheckedChange = { enabled -> onPhoneToolsChanged { copy(enabled = enabled) } })
            }
            Text("Let AI send alerts and check your workspace.", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            toolRows.forEachIndexed { index, (label, description, icon) ->
                val checked = when (label) {
                    "Alerts" -> phoneTools.alerts
                    "Workspace files" -> phoneTools.workspaceFiles
                    "Device info" -> phoneTools.deviceInfo
                    "Clipboard" -> phoneTools.clipboard
                    else -> phoneTools.desktopControl
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WorkspaceIconView(icon, label, tint = colors.textSecondary)
                    Column(Modifier.weight(1f)) {
                        Text(label, color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                        Text(description, color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    if (label == "Alerts") TextButton(onClick = onTestAlert, modifier = Modifier.heightIn(min = 48.dp)) { Text("Test") }
                    Switch(checked = checked, onCheckedChange = { value ->
                        onPhoneToolsChanged {
                            when (label) {
                                "Alerts" -> copy(alerts = value)
                                "Workspace files" -> copy(workspaceFiles = value)
                                "Device info" -> copy(deviceInfo = value)
                                "Clipboard" -> copy(clipboard = value)
                                else -> copy(desktopControl = value)
                            }
                        }
                    })
                }
                if (index < toolRows.lastIndex) Canvas(Modifier.fillMaxWidth().height(1.dp).padding(start = 32.dp)) {
                    drawLine(colors.borderSubtle, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx())
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Extra Servers", Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Surface(Modifier.heightIn(min = 48.dp).tactileClickable { showAdd = true }, color = colors.surface, shape = WorkspaceShapes.pill) {
                    Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        WorkspaceIconView(WorkspaceIcons.Plus, "Add server", size = 18.dp)
                        Text("Add", color = colors.textPrimary)
                    }
                }
            }
        }
        if (servers.isEmpty()) item { Text("No extra servers added.", Modifier.padding(vertical = 12.dp), color = colors.textMuted) }
        items(servers, key = { it.name }) { server ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(server.name, color = colors.textPrimary)
                    Text(if (server.url != null) "Web" else "Command", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = server.enabled, onCheckedChange = { enabled -> onChanged(servers.map { if (it.name == server.name) it.copy(enabled = enabled) else it }) })
                TextButton(onClick = { onChanged(servers.filterNot { it.name == server.name }) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove") }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).tactileClickable { onPhoneToolsChanged { copy(filterExpanded = !filterExpanded) } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Tool filter", Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                Text("${phoneTools.activeCount} of ${toolRows.size} tools active", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                WorkspaceIconView(WorkspaceIcons.CaretDown, "Toggle tool filter", modifier = Modifier.rotate(if (phoneTools.filterExpanded) 180f else 0f))
            }
            AnimatedVisibility(
                visible = phoneTools.filterExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                OutlinedTextField(
                    value = phoneTools.filter,
                    onValueChange = { value -> onPhoneToolsChanged { copy(filter = value) } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Allowed tool names") },
                    singleLine = true,
                )
            }
        }
        item { Spacer(Modifier.size(12.dp)) }
    }

    if (showAdd) ModalBottomSheet(
        onDismissRequest = { showAdd = false },
        containerColor = colors.surface,
        tonalElevation = 0.dp,
        shape = WorkspaceShapes.sheet,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text("Add server", color = colors.textPrimary, style = MaterialTheme.typography.titleLarge) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(Modifier.weight(1f).height(40.dp).tactileClickable { kind = ServerKind.WEB }, color = if (kind == ServerKind.WEB) colors.accent else colors.surfaceLow, shape = WorkspaceShapes.pill) {
                        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Web URL", color = if (kind == ServerKind.WEB) colors.onAccent else colors.textPrimary, maxLines = 1, softWrap = false)
                        }
                    }
                    Surface(Modifier.weight(1f).height(40.dp).tactileClickable { kind = ServerKind.COMMAND }, color = if (kind == ServerKind.COMMAND) colors.accent else colors.surfaceLow, shape = WorkspaceShapes.pill) {
                        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Command", color = if (kind == ServerKind.COMMAND) colors.onAccent else colors.textPrimary, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, shape = WorkspaceShapes.composer) }
            item {
                if (kind == ServerKind.WEB) {
                    OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text("Web URL") }, singleLine = true, shape = WorkspaceShapes.composer)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text("Executable") }, supportingText = { Text("Use a full path, like /usr/bin/tool") }, singleLine = true, shape = WorkspaceShapes.composer)
                        OutlinedTextField(args, { args = it }, Modifier.fillMaxWidth(), label = { Text("Arguments") }, singleLine = true, shape = WorkspaceShapes.composer)
                    }
                }
            }
            item {
                Button(
                    onClick = {
                        val server = if (kind == ServerKind.WEB) McpServerConfig(name.trim(), url = address.trim())
                        else McpServerConfig(name.trim(), command = address.trim(), args = args.trim().split(Regex("\\s+")).filter(String::isNotBlank))
                        if (server.name.isNotBlank() && (server.url?.isNotBlank() == true || server.command?.isNotBlank() == true)) {
                            onChanged(servers.filterNot { it.name == server.name } + server)
                            name = ""; address = ""; args = ""; showAdd = false
                        }
                    },
                    enabled = name.isNotBlank() && address.isNotBlank() && (kind != ServerKind.COMMAND || address.trim().startsWith('/')),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                ) { Text("Add") }
            }
            item { Spacer(Modifier.size(12.dp)) }
        }
    }
}
