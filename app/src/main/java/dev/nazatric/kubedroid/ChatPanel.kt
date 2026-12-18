package dev.nazatric.kubedroid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import dev.nazatric.kubedroid.core.agent.AgentCatalog
import dev.nazatric.kubedroid.core.agent.AgentId
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
import dev.nazatric.kubedroid.core.ui.WorkspaceEmptyState
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable

@Composable
internal fun ChatPanel(
    modifier: Modifier,
    chatState: ChatAgentState,
    agentStatuses: Map<AgentId, AgentInstallStatus>,
    linuxReady: Boolean,
    onAgentSelect: (AgentId) -> Unit,
    onConnect: () -> Unit,
    onPermission: (String?) -> Unit,
    onOpenAiTools: () -> Unit,
) {
    val colors = WorkspaceThemeColors
    val selectedAgent = AgentCatalog.get(chatState.agentId)
    val canUseChat = canUseAcpChat(linuxReady, agentStatuses[chatState.agentId])
    var pickerOpen by remember { mutableStateOf(false) }
    val messageListState = rememberLazyListState()
    LaunchedEffect(chatState.messages.size, chatState.messages.lastOrNull()?.text) {
        if (chatState.messages.isNotEmpty()) messageListState.animateScrollToItem(chatState.messages.lastIndex)
    }
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Surface(
                    Modifier.heightIn(min = 48.dp).tactileClickable { pickerOpen = true }
                        .semantics { contentDescription = "Choose ACP agent" },
                    color = colors.surfaceLow,
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(selectedAgent.name, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                        Text("  v", color = colors.textSecondary)
                    }
                }
                DropdownMenu(expanded = pickerOpen, onDismissRequest = { pickerOpen = false }) {
                    AcpAgentSpec.acpAgents.forEach { capability ->
                        val agent = AgentCatalog.get(capability.agentId)
                        DropdownMenuItem(
                            text = { Text(agent.name) },
                            onClick = { pickerOpen = false; onAgentSelect(agent.id) },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(connectionLabel(chatState.connection), color = colors.textSecondary, style = MaterialTheme.typography.labelMedium)
        }

        if (!canUseChat) {
            Column(
                Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                WorkspaceEmptyState(
                    icon = if (!linuxReady) WorkspaceIcons.TerminalWindow else WorkspaceIcons.ChatsTeardrop,
                    title = when {
                        !linuxReady -> "Set up Linux first"
                        agentStatuses[chatState.agentId] == AgentInstallStatus.CHECKING -> "Checking ${selectedAgent.name}"
                        else -> "Install ${selectedAgent.name}"
                    },
                    message = when {
                        !linuxReady -> "Chat runs a real agent in your Linux workspace."
                        agentStatuses[chatState.agentId] == AgentInstallStatus.CHECKING -> "Confirming whether the agent is available."
                        else -> "Install an ACP-capable agent to start a live chat."
                    },
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Button(
                    onClick = onOpenAiTools,
                    modifier = Modifier.padding(top = 14.dp).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                ) { Text("Open AI Tools") }
            }
        } else if (chatState.messages.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                WorkspaceEmptyState(
                    icon = WorkspaceIcons.ChatsTeardrop,
                    title = "Start a conversation",
                    message = "Messages stream directly from ${selectedAgent.name}.",
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                when {
                    chatState.connection == AcpConnectionState.CONNECTING || chatState.connection == AcpConnectionState.RECONNECTING -> Text(
                        "Connecting…", color = colors.textSecondary, modifier = Modifier.padding(top = 12.dp),
                    )
                    chatState.connection is AcpConnectionState.ERROR -> TextButton(onClick = onConnect, modifier = Modifier.heightIn(min = 48.dp)) { Text("Reconnect") }
                    else -> TextButton(onClick = onConnect, modifier = Modifier.heightIn(min = 48.dp)) { Text("Connect") }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                state = messageListState,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(chatState.messages, key = { it.id }) { message ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (message.assistant) Arrangement.Start else Arrangement.End,
                    ) {
                        Surface(
                            color = if (message.assistant) colors.surfaceLow else colors.surfaceRaised,
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Text(message.text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = colors.textPrimary)
                        }
                    }
                }
                if (chatState.connection == AcpConnectionState.BUSY && chatState.messages.lastOrNull()?.assistant != true) {
                    item { Text("Thinking…", color = colors.textMuted, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }

        chatState.errorMessage?.let { message ->
            Text(message, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
        }
        if (chatState.connection is AcpConnectionState.ERROR && canUseChat) {
            TextButton(onClick = onConnect, modifier = Modifier.heightIn(min = 48.dp)) { Text("Reconnect") }
        }
    }

    chatState.permission?.let { permission ->
        AlertDialog(
            onDismissRequest = { onPermission(null) },
            title = { Text("Allow this action?") },
            text = { Text(permission.title.ifBlank { "The agent requested permission." }) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    permission.options.forEach { (id, label) ->
                        Button(
                            onClick = { onPermission(id) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        ) { Text(label) }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { onPermission(null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Deny") } },
        )
    }
}

private fun connectionLabel(state: AcpConnectionState): String = when (state) {
    AcpConnectionState.DISCONNECTED -> "Not connected"
    AcpConnectionState.CONNECTING -> "Connecting"
    AcpConnectionState.READY -> "Ready"
    AcpConnectionState.BUSY -> "Responding"
    AcpConnectionState.RECONNECTING -> "Reconnecting"
    is AcpConnectionState.ERROR -> "Connection issue"
}
