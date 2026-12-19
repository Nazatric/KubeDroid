package dev.nazatric.kubedroid

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import dev.nazatric.kubedroid.core.agent.AgentCatalog
import dev.nazatric.kubedroid.core.agent.AgentId
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
import dev.nazatric.kubedroid.core.ui.AssistantTimelineTurn
import dev.nazatric.kubedroid.core.ui.UserTimelineMessage
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.rememberWorkspaceHaptics
import dev.nazatric.kubedroid.core.ui.tactileClickable
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatPanel(
    modifier: Modifier,
    chatState: ChatAgentState,
    agentStatuses: Map<AgentId, AgentInstallStatus>,
    linuxReady: Boolean,
    onAgentSelect: (AgentId) -> Unit,
    onConnect: () -> Unit,
    onModelSelect: (String) -> Unit,
    onPermission: (String?) -> Unit,
    onCancel: () -> Unit,
    onOpenAiTools: () -> Unit,
    onOpenTerminal: () -> Unit,
    parallelSessionIds: List<String>,
    parallelSessions: List<ParallelChatSessionState>,
    parallelMessage: String?,
    onOpenParallelSession: () -> Unit,
    onSendParallelPrompt: (String, String) -> Unit,
    onCloseParallelSession: (String) -> Boolean,
) {
    val colors = WorkspaceThemeColors
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val selectedAgent = AgentCatalog.get(chatState.agentId)
    val installedChatAgents = ChatAgentUiPolicy.installedChatAgents(agentStatuses)
    val canUseChat = canUseAcpChat(linuxReady, agentStatuses[chatState.agentId])
    val haptics = rememberWorkspaceHaptics()
    var switcherOpen by remember { mutableStateOf(false) }
    var parallelOpen by remember { mutableStateOf(false) }
    var parallelPrompt by remember { mutableStateOf("") }
    var selectedParallelId by remember { mutableStateOf<String?>(null) }
    var detailsExpanded by remember(chatState.agentId) { mutableStateOf(false) }
    LaunchedEffect(parallelSessionIds) { selectedParallelId = parallelSessionIds.lastOrNull() }
    val messageListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val atBottom by remember {
        derivedStateOf {
            val lastVisible = messageListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= messageListState.layoutInfo.totalItemsCount - 1
        }
    }
    val lastMessage = chatState.messages.lastOrNull()
    LaunchedEffect(chatState.messages.size, lastMessage?.text, lastMessage?.thoughtText, lastMessage?.toolCalls, lastMessage?.planSteps) {
        if (atBottom && chatState.messages.isNotEmpty()) messageListState.animateScrollToItem(chatState.messages.lastIndex)
    }
    LaunchedEffect(lastMessage?.stopReason) {
        if (lastMessage?.stopReason != null) haptics.success()
    }
    LaunchedEffect(chatState.errorMessage, chatState.permission?.requestId) {
        if (chatState.errorMessage != null || chatState.permission != null) haptics.attention()
    }

    Column(modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (installedChatAgents.isNotEmpty()) StatusSwitcherPill(
            state = chatState.connection,
            title = selectedAgent.name,
            modelName = chatState.availableModels.firstOrNull { it.id == chatState.currentModelId }?.let { it.name ?: it.id } ?: chatState.currentModelId,
            onClick = {
                keyboardController?.hide()
                focusManager.clearFocus()
                switcherOpen = true
            },
        )
        val connecting = chatState.connection == AcpConnectionState.CONNECTING || chatState.connection == AcpConnectionState.RECONNECTING
        when {
            !canUseChat -> Column(
                Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(if (installedChatAgents.isEmpty()) "Add an AI agent" else "Chat", color = colors.textPrimary, style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (installedChatAgents.isEmpty()) "Install OpenCode or Gemini to chat here."
                    else when {
                        !linuxReady -> "Set up Linux to start chatting."
                        agentStatuses[chatState.agentId] == AgentInstallStatus.CHECKING -> "Checking your agents."
                        agentStatuses[chatState.agentId] == AgentInstallStatus.ERROR -> "Could not check agents."
                        else -> "Install OpenCode or Gemini to chat here."
                    },
                    Modifier.padding(top = 8.dp), color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium,
                )
                if (installedChatAgents.isEmpty() || linuxReady) Button(
                    onClick = onOpenAiTools,
                    modifier = Modifier.padding(top = 14.dp).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                ) { Text("Open AI Tools") }
            }
            chatState.messages.isEmpty() && connecting -> ChatConnectingIndicator(Modifier.fillMaxWidth().weight(1f))
            chatState.messages.isEmpty() && chatState.errorMessage != null -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                ChatConnectionErrorCard(
                    modifier = Modifier.fillMaxWidth(),
                    message = chatState.errorMessage ?: "Could not connect to this agent",
                    details = chatState.technicalDetail.orEmpty(),
                    expanded = detailsExpanded,
                    onDetails = { detailsExpanded = !detailsExpanded },
                    onRetry = onConnect,
                    onOpenTerminal = onOpenTerminal,
                )
            }
            chatState.messages.isEmpty() -> Column(
                Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Start a conversation", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Text("Your messages will show here.", Modifier.padding(top = 6.dp), color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                if (chatState.connection == AcpConnectionState.DISCONNECTED) {
                    TextButton(onClick = onConnect, modifier = Modifier.heightIn(min = 48.dp)) { Text("Connect") }
                }
            }
            else -> Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = messageListState,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(chatState.messages, key = { it.id }) { message ->
                        if (message.assistant) AssistantTimelineTurn(message.toAssistantTurn())
                        else UserTimelineMessage(message.text)
                    }
                    if (chatState.connection == AcpConnectionState.BUSY && chatState.messages.lastOrNull()?.isStreaming != true) {
                        item { Text("Working...", color = colors.textMuted, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (chatState.connection == AcpConnectionState.BUSY && chatState.watchdogHint != null) {
                        item {
                            Surface(Modifier.fillMaxWidth(), color = colors.surfaceLow, shape = WorkspaceShapes.panel) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Still waiting on ${chatState.watchdogAgentName ?: selectedAgent.name}...", color = colors.danger, style = MaterialTheme.typography.titleSmall)
                                    Text(chatState.watchdogHint, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { detailsExpanded = !detailsExpanded }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Details") }
                                        TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
                                    }
                                    if (detailsExpanded) Text(chatState.watchdogDetails.orEmpty(), color = colors.danger, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                if (!atBottom) Surface(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).size(48.dp)
                        .tactileClickable(onClick = {
                            if (chatState.messages.isNotEmpty()) coroutineScope.launch { messageListState.animateScrollToItem(chatState.messages.lastIndex) }
                        })
                        .semantics { contentDescription = "Jump to latest message" },
                    color = colors.surfaceRaised,
                    shape = WorkspaceShapes.pill,
                ) {
                    Box(contentAlignment = Alignment.Center) { WorkspaceIconView(WorkspaceIcons.ArrowDown, "Jump to latest message") }
                }
                if (connecting) ChatConnectingIndicator(Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
            }
        }
        if (chatState.errorMessage == null && chatState.technicalDetail != null && chatState.messages.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                TextButton(onClick = { detailsExpanded = !detailsExpanded }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (detailsExpanded) "Hide turn diagnostics" else "Turn diagnostics")
                }
                if (detailsExpanded) Text(
                    chatState.technicalDetail.orEmpty(),
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 8,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        if (chatState.errorMessage != null && chatState.messages.isNotEmpty() && installedChatAgents.isNotEmpty() && !connecting) {
            ChatConnectionErrorCard(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                message = chatState.errorMessage ?: "The agent could not finish that message",
                details = chatState.technicalDetail.orEmpty(),
                expanded = detailsExpanded,
                onDetails = { detailsExpanded = !detailsExpanded },
                onRetry = onConnect,
                onOpenTerminal = onOpenTerminal,
            )
        }

    }

    if (switcherOpen && chatState.permission == null) {
        ModalBottomSheet(
            onDismissRequest = { switcherOpen = false },
            containerColor = colors.surface,
            tonalElevation = 0.dp,
            shape = WorkspaceShapes.sheet,
        ) {
            Surface(
                Modifier.fillMaxWidth().border(1.dp, colors.borderSubtle, WorkspaceShapes.sheet),
                color = colors.surface,
                shape = WorkspaceShapes.sheet,
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Agent", color = colors.textSecondary, style = MaterialTheme.typography.labelLarge)
                    AcpAgentSpec.acpAgents.forEach { capability ->
                        val agent = AgentCatalog.get(capability.agentId)
                        val installed = agentStatuses[agent.id] == AgentInstallStatus.INSTALLED
                        if (installed) SwitcherRow(agent.name, selected = agent.id == chatState.agentId, onClick = { onAgentSelect(agent.id); switcherOpen = false })
                    }
                    if (AcpAgentSpec.acpAgents.none { agentStatuses[it.agentId] == AgentInstallStatus.INSTALLED }) {
                        Text("Install OpenCode or Gemini to chat here.", color = colors.textSecondary)
                        SwitcherActionRow("Open AI Tools", WorkspaceIcons.Plug) { switcherOpen = false; onOpenAiTools() }
                    }
                    if (installedChatAgents.isNotEmpty() && (chatState.connection == AcpConnectionState.DISCONNECTED || chatState.connection is AcpConnectionState.ERROR || chatState.connection == AcpConnectionState.CONNECTING || chatState.connection == AcpConnectionState.RECONNECTING)) {
                        SwitcherActionRow(
                            "Reconnect",
                            WorkspaceIcons.ArrowClockwise,
                            enabled = chatState.connection != AcpConnectionState.CONNECTING && chatState.connection != AcpConnectionState.RECONNECTING,
                        ) { switcherOpen = false; onConnect() }
                    }
                    SwitcherActionRow(if (parallelSessionIds.isEmpty()) "Other sessions" else "Other sessions (${parallelSessionIds.size})", WorkspaceIcons.ChatsTeardrop) {
                        switcherOpen = false; parallelOpen = true
                    }
                    if (chatState.availableModels.isNotEmpty()) {
                        Text("Model", color = colors.textSecondary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        chatState.availableModels.forEach { model ->
                            SwitcherRow(
                                model.name ?: model.id,
                                selected = model.id == chatState.currentModelId,
                                enabled = chatState.connection == AcpConnectionState.READY,
                                onClick = { onModelSelect(model.id); switcherOpen = false },
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).tactileClickable { switcherOpen = false; onOpenTerminal() },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WorkspaceIconView(WorkspaceIcons.TerminalWindow, "Open in Terminal")
                        Text("Open in Terminal", color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }

    if (parallelOpen) ModalBottomSheet(
        onDismissRequest = { parallelOpen = false },
        containerColor = colors.surface,
        shape = WorkspaceShapes.sheet,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Other sessions", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            Text("Each uses its own project folder.", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            parallelMessage?.let { Text(it, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
            parallelSessions.forEach { session ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(session.id, Modifier.weight(1f), color = colors.textPrimary)
                        Text(session.connection.toString().substringBefore('('), color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = { selectedParallelId = session.id }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (selectedParallelId == session.id) "Selected" else "Select") }
                        TextButton(onClick = { onCloseParallelSession(session.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
                    }
                    session.error?.let { Text(it, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                    if (session.output.isNotBlank()) Text(session.output, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 5)
                }
            }
            if (selectedParallelId != null) {
                androidx.compose.material3.OutlinedTextField(
                    value = parallelPrompt, onValueChange = { parallelPrompt = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Message this session") },
                )
                TextButton(
                    enabled = parallelPrompt.isNotBlank(),
                    onClick = { selectedParallelId?.let { onSendParallelPrompt(it, parallelPrompt); parallelPrompt = "" } },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Send") }
            }
            TextButton(
                enabled = parallelSessionIds.size < 2,
                onClick = onOpenParallelSession,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(if (parallelSessionIds.size < 2) "New session" else "Close a session first") }
        }
    }

    chatState.permission?.let { permission ->
        ModalBottomSheet(
            onDismissRequest = { onPermission(null) },
            containerColor = colors.surface,
            tonalElevation = 0.dp,
            shape = WorkspaceShapes.sheet,
        ) {
            Surface(
                Modifier.fillMaxWidth().border(1.dp, colors.borderSubtle, WorkspaceShapes.sheet),
                color = colors.surface,
                shape = WorkspaceShapes.sheet,
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WorkspaceIconView(WorkspaceIcons.WarningCircle, "Permission needed", tint = colors.accent)
                        Text("Allow this action?", color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
                    }
                    Surface(Modifier.fillMaxWidth(), color = colors.surfaceLow, shape = WorkspaceShapes.panel) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(permission.title, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
                            permission.detail?.takeIf(String::isNotBlank)?.takeUnless { it.trimStart().startsWith('{') || it.trimStart().startsWith('[') }?.let {
                                Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = { onPermission(null) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Deny") }
                        val allowOption = permissionOptionForAction(permission.options, allowAlways = false)
                        if (allowOption != null) Button(
                            onClick = { onPermission(allowOption) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        ) { Text("Allow") }
                    }
                    permissionOptionForAction(permission.options, allowAlways = true)?.let { always ->
                        TextButton(onClick = { onPermission(always) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Always allow") }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusSwitcherPill(
    state: AcpConnectionState,
    title: String,
    modelName: String?,
    onClick: () -> Unit,
) {
    val colors = WorkspaceThemeColors
    val tint = when (state) {
        AcpConnectionState.READY -> colors.success
        AcpConnectionState.BUSY, AcpConnectionState.CONNECTING, AcpConnectionState.RECONNECTING -> colors.accent
        AcpConnectionState.DISCONNECTED -> colors.textMuted
        is AcpConnectionState.ERROR -> colors.danger
    }
    val status = when (state) {
        AcpConnectionState.READY -> "Ready"
        AcpConnectionState.BUSY -> "Working"
        AcpConnectionState.CONNECTING, AcpConnectionState.RECONNECTING -> "Connecting"
        AcpConnectionState.DISCONNECTED, is AcpConnectionState.ERROR -> "Offline"
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).tactileClickable(onClick = onClick)
            .semantics { contentDescription = "$status, $title, choose agent or model" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(status, color = tint, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            modelName?.let { Text(it, color = colors.textMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
        }
        WorkspaceIconView(WorkspaceIcons.CaretDown, "Choose agent or model", size = 18.dp)
    }
}

@Composable
private fun ChatConnectingIndicator(modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    Row(modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
        CircularProgressIndicator(Modifier.size(18.dp), color = colors.accent, strokeWidth = 2.dp)
        Text("Connecting...", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ChatConnectionErrorCard(
    modifier: Modifier,
    message: String,
    details: String,
    expanded: Boolean,
    onDetails: () -> Unit,
    onRetry: () -> Unit,
    onOpenTerminal: () -> Unit,
) {
    val colors = WorkspaceThemeColors
    Surface(
        modifier = modifier,
        color = colors.surface,
        shape = WorkspaceShapes.panel,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.danger),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkspaceIconView(WorkspaceIcons.WarningCircle, "Connection error", tint = colors.danger)
                Text(message, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                ) { Text("Retry") }
                OutlinedButton(
                    onClick = onOpenTerminal,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderSubtle),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary),
                ) { Text("Open Terminal", maxLines = 1, softWrap = false) }
            }
            TextButton(onClick = onDetails, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (expanded) "Hide details" else "Details")
            }
            if (expanded) Text(
                details.ifBlank { "No diagnostic details." },
                color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 8,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SwitcherRow(title: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).tactileClickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
        if (selected) WorkspaceIconView(WorkspaceIcons.Check, "Selected", tint = colors.accent)
    }
}
