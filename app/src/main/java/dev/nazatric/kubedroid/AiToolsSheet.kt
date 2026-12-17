package dev.nazatric.kubedroid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.nazatric.kubedroid.core.agent.AgentCatalog
import dev.nazatric.kubedroid.core.agent.AiProvider
import dev.nazatric.kubedroid.core.agent.ProbeStatus
import dev.nazatric.kubedroid.core.agent.ProviderKeyVault
import dev.nazatric.kubedroid.core.agent.ProviderProbe
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AiToolsTab { AGENTS, KEYS }

@Composable
fun AiToolsSheet(
    vault: ProviderKeyVault,
    onRunCommand: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableStateOf(AiToolsTab.AGENTS) }
    val colors = WorkspaceThemeColors
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.canvas) {
            Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
                    Text("AI Tools", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, modifier = Modifier.weight(1f).padding(start = 12.dp))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(AiToolsTab.AGENTS to "Agents", AiToolsTab.KEYS to "Keys").forEach { (item, label) ->
                        val selected = tab == item
                        Surface(
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).tactileClickable { tab = item },
                            color = if (selected) colors.accent else colors.surfaceLow,
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            Text(label, color = if (selected) colors.onAccent else colors.textPrimary, modifier = Modifier.padding(horizontal = 18.dp, vertical = 13.dp))
                        }
                    }
                }
                when (tab) {
                    AiToolsTab.AGENTS -> AgentList(onRunCommand)
                    AiToolsTab.KEYS -> ProviderList(vault)
                }
            }
        }
    }
}

@Composable
private fun AgentList(onRunCommand: (String) -> Unit) {
    val colors = WorkspaceThemeColors
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Choose a coding agent. Agents share your workspace, but keep separate settings.", color = colors.textSecondary, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp)) }
        items(AgentCatalog.all, key = { it.id.value }) { agent ->
            Surface(Modifier.fillMaxWidth(), color = colors.surfaceLow, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(agent.name, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                            Text(agent.shortDescription, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        agent.badge?.let { Text(it, color = colors.accent, style = MaterialTheme.typography.labelMedium) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onRunCommand(AgentCatalog.installCommand(agent, npmAvailable = false)) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Install") }
                        Button(
                            onClick = { onRunCommand(AgentCatalog.terminalCommand(agent, agent.launchCommand)) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        ) { Text("Open") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onRunCommand(AgentCatalog.terminalCommand(agent, agent.loginCommand)) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Sign in") }
                        TextButton(onClick = { onRunCommand(AgentCatalog.terminalCommand(agent, agent.uninstallCommand)) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Uninstall") }
                    }
                }
            }
        }
        item { Spacer(Modifier.size(12.dp)) }
    }
}

@Composable
private fun ProviderList(vault: ProviderKeyVault) {
    val colors = WorkspaceThemeColors
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Keys are encrypted on this device and passed to Linux agents through their environment.", color = colors.textSecondary, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp)) }
        items(AiProvider.entries, key = { it.name }) { provider ->
            ProviderKeyRow(provider, vault, refresh, onChanged = { refresh++ }, onMessage = { message = it })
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
    Surface(Modifier.fillMaxWidth(), color = colors.surfaceLow, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(provider.displayName, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                    Text(status.maskedHint ?: if (status.configured) "Key saved" else "No key saved", color = colors.textSecondary)
                }
                if (provider.keyPortalUrl != null) TextButton(
                    onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(provider.keyPortalUrl))) } },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Get key") }
            }
            if (provider == AiProvider.CUSTOM) {
                OutlinedTextField(
                    value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("API base URL") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
            }
            OutlinedTextField(
                value = key, onValueChange = { key = it }, label = { Text(if (status.configured) "Replace API key" else "API key") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { visible = !visible }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (visible) "Hide" else "Show") }
                },
            )
            Text("Connection: ${status.probeStatus.toCalmLabel()}", color = colors.textSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        runCatching { vault.set(provider, key, baseUrl.takeIf { provider == AiProvider.CUSTOM }) }
                            .onSuccess { key = ""; onChanged(); onMessage("Key saved securely") }
                            .onFailure { onMessage("Could not save key. Check the value and try again.") }
                    },
                    enabled = key.isNotBlank(), modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                ) { Text("Save") }
                OutlinedButton(
                    onClick = {
                        probing = true
                        scope.launch(Dispatchers.IO) {
                            val result = ProviderProbe(vault).probe(provider)
                            withContext(Dispatchers.Main) { probing = false; onChanged(); onMessage("Connection: ${result.toCalmLabel()}") }
                        }
                    },
                    enabled = status.configured && !probing,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(if (probing) "Checking…" else "Test") }
            }
            if (status.configured) TextButton(onClick = { vault.remove(provider); onChanged(); onMessage("Key removed") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove key") }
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
