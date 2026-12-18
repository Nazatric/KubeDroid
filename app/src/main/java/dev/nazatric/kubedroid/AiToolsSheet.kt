package dev.nazatric.kubedroid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import dev.nazatric.kubedroid.core.agent.AgentCatalog
import dev.nazatric.kubedroid.core.agent.AgentId
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
import dev.nazatric.kubedroid.core.agent.AgentManager
import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import dev.nazatric.kubedroid.core.agent.AiProvider
import dev.nazatric.kubedroid.core.agent.ProbeStatus
import dev.nazatric.kubedroid.core.agent.ProviderKeyVault
import dev.nazatric.kubedroid.core.agent.ProviderProbe
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.tactileClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AiToolsTab { AGENTS, KEYS, PLUGINS }

@Composable
fun AiToolsSheet(
    vault: ProviderKeyVault,
    agentManager: AgentManager,
    linuxReady: Boolean,
    onOpenTerminal: () -> Unit,
    onRunCommand: (String) -> Unit,
    mcpServers: List<McpServerConfig> = emptyList(),
    onMcpServersChanged: (List<McpServerConfig>) -> Unit = {},
    phoneTools: PhoneToolsPreferences = PhoneToolsPreferences(),
    onPhoneToolsChanged: (PhoneToolsPreferences.() -> PhoneToolsPreferences) -> Unit = {},
    onTestAlert: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableStateOf(AiToolsTab.AGENTS) }
    val agentStatuses by agentManager.statuses.collectAsState()
    LaunchedEffect(agentManager) { agentManager.refresh() }
    val colors = WorkspaceThemeColors
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.canvas) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().navigationBarsPadding().padding(top = 12.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        Modifier.size(48.dp).tactileClickable(onClick = onDismiss)
                            .semantics { contentDescription = "Back" },
                        color = colors.surfaceLow,
                        shape = RoundedCornerShape(16.dp),
                    ) { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        WorkspaceIconView(WorkspaceIcons.ArrowLeft, contentDescription = "Back")
                    } }
                    Text("AI Tools", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, modifier = Modifier.weight(1f).padding(start = 12.dp))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(AiToolsTab.AGENTS to "Agents", AiToolsTab.KEYS to "Keys", AiToolsTab.PLUGINS to "Plugins").forEach { (item, label) ->
                        val selected = tab == item
                        Surface(
                            modifier = Modifier.weight(1f).height(40.dp).tactileClickable { tab = item },
                            color = if (selected) colors.accent else colors.surfaceLow,
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(label, color = if (selected) colors.onAccent else colors.textPrimary, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                when (tab) {
                    AiToolsTab.AGENTS -> if (linuxReady) AgentList(agentStatuses, onRunCommand, agentManager) else AgentSetup(onOpenTerminal)
                    AiToolsTab.KEYS -> ProviderList(vault)
                    AiToolsTab.PLUGINS -> McpPluginList(mcpServers, onMcpServersChanged, phoneTools, onPhoneToolsChanged, onTestAlert)
                }
            }
        }
    }
}

@Composable
private fun AgentSetup(onOpenTerminal: () -> Unit) {
    val colors = WorkspaceThemeColors
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Set up Linux first", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
        Button(
            onClick = onOpenTerminal,
            modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
        ) { Text("Open Terminal") }
    }
}

@Composable
private fun AgentList(
    statuses: Map<AgentId, AgentInstallStatus>,
    onRunCommand: (String) -> Unit,
    manager: AgentManager,
) {
    val colors = WorkspaceThemeColors
    var removeAgent by remember { mutableStateOf<dev.nazatric.kubedroid.core.agent.CodingAgent?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(AgentCatalog.all, key = { it.id.value }) { agent ->
            val status = statuses[agent.id] ?: AgentInstallStatus.CHECKING
            Surface(Modifier.fillMaxWidth(), color = colors.surfaceLow, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(agent.name, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                            Text(if (AcpAgentSpec.forAgent(agent.id).supportsAcp) "Chat ready" else "Terminal mode", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (status == AgentInstallStatus.CHECKING) CircularProgressIndicator(
                            modifier = Modifier.size(22.dp), color = colors.textMuted, strokeWidth = 2.dp,
                        )
                    }
                    when (status) {
                        AgentInstallStatus.CHECKING -> Text("Checking", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                        AgentInstallStatus.NOT_INSTALLED -> {
                            Text("Not installed", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                            Button(
                                onClick = { manager.invalidate(agent); onRunCommand("bash /workspace/.kubedroid/bin/kubedroid-agent install ${agent.wrapperId}") },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                            ) { Text("Install") }
                        }
                        AgentInstallStatus.ERROR -> {
                            Text("Could not check", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { manager.refresh() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Retry") }
                        }
                        AgentInstallStatus.INSTALLED -> Row(
                            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { onRunCommand("bash /workspace/.kubedroid/bin/kubedroid-agent run ${agent.wrapperId}") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                            ) { Text("Open") }
                            TextButton(
                                onClick = { onRunCommand("bash /workspace/.kubedroid/bin/kubedroid-agent login ${agent.wrapperId}") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text("Sign in") }
                            androidx.compose.foundation.layout.Box(
                                Modifier.size(48.dp).tactileClickable { removeAgent = agent }
                                    .semantics { contentDescription = "Remove ${agent.name}" },
                                contentAlignment = Alignment.Center,
                            ) {
                                WorkspaceIconView(WorkspaceIcons.X, contentDescription = "Remove ${agent.name}")
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.size(12.dp)) }
    }
    removeAgent?.let { agent ->
        AlertDialog(
            onDismissRequest = { removeAgent = null },
            containerColor = colors.surface,
            title = { Text("Remove ${agent.name}?") },
            text = { Text("This removes the agent tools.") },
            confirmButton = {
                Button(
                    onClick = {
                        manager.invalidate(agent)
                        onRunCommand("bash /workspace/.kubedroid/bin/kubedroid-agent uninstall ${agent.wrapperId}")
                        removeAgent = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removeAgent = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") } },
        )
    }
}

internal object ProviderAccordionReducer {
    fun toggle(openProvider: AiProvider?, tappedProvider: AiProvider): AiProvider? =
        if (openProvider == tappedProvider) null else tappedProvider
}

@Composable
private fun ProviderList(vault: ProviderKeyVault) {
    val colors = WorkspaceThemeColors
    var refresh by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var expandedProvider by remember { mutableStateOf<AiProvider?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text("Your keys stay encrypted on this device.", color = colors.textSecondary, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp)) }
        items(AiProvider.entries, key = { it.name }) { provider ->
            ProviderKeyRow(
                provider = provider,
                vault = vault,
                refresh = refresh,
                expanded = expandedProvider == provider,
                onToggle = { expandedProvider = ProviderAccordionReducer.toggle(expandedProvider, provider) },
                onChanged = { refresh++ },
                onMessage = { message = it },
            )
        }
        item { message?.let { Text(it, color = colors.textSecondary, modifier = Modifier.padding(vertical = 12.dp)) } }
        item { Spacer(Modifier.size(12.dp)) }
    }
}

@Composable
private fun ProviderKeyRow(
    provider: AiProvider,
    vault: ProviderKeyVault,
    refresh: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onChanged: () -> Unit,
    onMessage: (String?) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE") val refreshGuard = refresh
    val colors = WorkspaceThemeColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status = vault.allStatuses().first { it.provider == provider }
    var key by remember(provider, refresh) { mutableStateOf("") }
    var baseUrl by remember(provider, refresh) { mutableStateOf(status.baseUrl.orEmpty()) }
    var visible by remember(provider) { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    val statusLabel = when {
        status.probeStatus == ProbeStatus.CONNECTED -> "Connected"
        status.configured && status.probeStatus in setOf(ProbeStatus.INVALID_KEY, ProbeStatus.INVALID_URL) -> "Needs attention"
        status.configured -> "Saved"
        else -> "Not set"
    }
    val statusColor = when {
        status.probeStatus == ProbeStatus.CONNECTED -> colors.success
        status.configured && statusLabel != "Saved" -> colors.danger
        status.configured -> colors.accent
        else -> colors.textMuted
    }
    Column(Modifier.fillMaxWidth()) {
        val rotation by androidx.compose.animation.core.animateFloatAsState(if (expanded) 180f else 0f, label = "keyRowChevron")
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).tactileClickable(onClick = onToggle)
                .semantics { contentDescription = "${provider.displayName}, $statusLabel" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(provider.displayName, Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleSmall)
            Text(statusLabel, color = statusColor, style = MaterialTheme.typography.labelSmall)
            WorkspaceIconView(WorkspaceIcons.CaretDown, if (expanded) "Collapse ${provider.displayName}" else "Expand ${provider.displayName}", Modifier.rotate(rotation), size = 18.dp)
        }
        androidx.compose.animation.AnimatedVisibility(expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (provider.keyPortalUrl != null) TextButton(
                    onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(provider.keyPortalUrl))) } },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Get key") }
                if (provider == AiProvider.CUSTOM) OutlinedTextField(
                    value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Server URL") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
                OutlinedTextField(
                    value = key, onValueChange = { key = it }, label = { Text(if (status.configured) "Replace API key" else "API key") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { visible = !visible }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (visible) "Hide" else "Show") }
                    },
                )
                Text("Connection · ${status.probeStatus.toCalmLabel()}", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            runCatching { vault.set(provider, key, baseUrl.takeIf { provider == AiProvider.CUSTOM }) }
                                .onSuccess { key = ""; onChanged(); onMessage("Key saved") }
                                .onFailure { onMessage("Check the key and try again") }
                        },
                        enabled = key.isNotBlank(), modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    ) { Text("Save") }
                    TextButton(
                        onClick = {
                            probing = true
                            scope.launch(Dispatchers.IO) {
                                val result = ProviderProbe(vault).probe(provider)
                                withContext(Dispatchers.Main) { probing = false; onChanged(); onMessage("Connection · ${result.toCalmLabel()}") }
                            }
                        },
                        enabled = status.configured && !probing,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text(if (probing) "Checking..." else "Test") }
                    if (status.configured) TextButton(onClick = { vault.remove(provider); onChanged(); onMessage("Key removed") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove") }
                }
            }
        }
    }
}

private fun ProbeStatus.toCalmLabel(): String = when (this) {
    ProbeStatus.UNKNOWN -> "Not tested"
    ProbeStatus.CONNECTED -> "Connected"
    ProbeStatus.INVALID_KEY -> "Key needs attention"
    ProbeStatus.RATE_LIMITED -> "Rate limited"
    ProbeStatus.NO_INTERNET -> "No internet"
    ProbeStatus.SERVER_ERROR -> "Provider unavailable"
    ProbeStatus.INVALID_URL -> "Check provider URL"
}
