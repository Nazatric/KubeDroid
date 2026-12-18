package dev.nazatric.kubedroid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors

@Composable
internal fun McpPluginList(servers: List<McpServerConfig>, onChanged: (List<McpServerConfig>) -> Unit) {
    val colors = WorkspaceThemeColors
    var name by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var args by remember { mutableStateOf("") }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Agent MCP plugins", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text("Sent to compatible agents. Saved on this device.", color = colors.textSecondary)
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Server name") }, singleLine = true)
                OutlinedTextField(command, { command = it }, Modifier.fillMaxWidth(), label = { Text("Executable") }, singleLine = true)
                OutlinedTextField(args, { args = it }, Modifier.fillMaxWidth(), label = { Text("Arguments (space separated)") }, singleLine = true)
                Button(
                    onClick = {
                        val entry = McpServerConfig(name.trim(), command = command.trim(), args = args.trim().takeIf { it.isNotEmpty() }?.split(Regex("\\s+" )).orEmpty())
                        onChanged(servers.filterNot { it.name == entry.name } + entry)
                        name = ""; command = ""; args = ""
                    },
                    enabled = name.isNotBlank() && command.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                ) { Text("Add plugin") }
            }
        }
        if (servers.isEmpty()) {
            item {
                Surface(Modifier.fillMaxWidth(), color = colors.surfaceLow, shape = RoundedCornerShape(18.dp)) {
                    Text("No MCP plugins configured", Modifier.padding(18.dp), color = colors.textSecondary)
                }
            }
        } else items(servers, key = { it.name }) { server ->
            Surface(Modifier.fillMaxWidth(), color = colors.surfaceLow, shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(server.name, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                    Text(listOfNotNull(server.command, server.url).joinToString(" · "), color = colors.textSecondary)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = {
                            onChanged(servers.map { if (it.name == server.name) it.copy(enabled = !it.enabled) else it })
                        }) { Text(if (server.enabled) "Disable" else "Enable") }
                        TextButton(onClick = { onChanged(servers.filterNot { it.name == server.name }) }) { Text("Remove") }
                    }
                }
            }
        }
        item { Spacer(Modifier.padding(bottom = 8.dp)) }
    }
}
