package dev.nazatric.kubedroid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GitHubSignInDialog(onDismiss: () -> Unit) {
    val colors = WorkspaceThemeColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { GitHubApi() }
    val tokenStore = remember { GitHubTokenStore() }
    var token by remember { mutableStateOf("") }
    var account by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var device by remember { mutableStateOf<GitHubApi.DeviceCode?>(null) }
    var deviceStatus by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val saved = tokenStore.read()
        if (saved != null) account = withContext(Dispatchers.IO) { runCatching { api.validateToken(saved) }.getOrNull() }
    }
    LaunchedEffect(device?.deviceCode) {
        val active = device ?: return@LaunchedEffect
        val started = System.currentTimeMillis()
        var pause = active.intervalSeconds
        while (System.currentTimeMillis() - started < active.expiresInSeconds * 1000) {
            delay(pause * 1000)
            when (val result = withContext(Dispatchers.IO) { runCatching { api.pollDeviceFlow(active.deviceCode) }.getOrNull() }) {
                is GitHubApi.DevicePoll.Authorized -> {
                    runCatching {
                        withContext(Dispatchers.IO) { api.validateToken(result.token) }.also { tokenStore.save(result.token) }
                    }.onSuccess { account = it; device = null; deviceStatus = null }
                        .onFailure { error = "Sign-in could not finish" }
                    break
                }
                GitHubApi.DevicePoll.Pending -> Unit
                GitHubApi.DevicePoll.SlowDown -> pause += 5
                GitHubApi.DevicePoll.Expired -> { deviceStatus = "Code expired. Try again."; device = null; break }
                GitHubApi.DevicePoll.Denied, null -> { deviceStatus = "Sign-in was not approved."; device = null; break }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("GitHub") },
        text = {
            Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (account != null) {
                    Text("Signed in as $account", color = colors.textPrimary)
                    TextButton(onClick = { tokenStore.clear(); account = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Sign out") }
                } else {
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Paste access token") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Button(
                        enabled = !working && token.isNotBlank(),
                        onClick = {
                            working = true
                            scope.launch {
                                runCatching {
                                    val login = withContext(Dispatchers.IO) { api.validateToken(token.trim()) }
                                    tokenStore.save(token.trim())
                                    login
                                }.onSuccess { account = it; token = "" }
                                    .onFailure { error = it.message ?: "Could not sign in" }
                                working = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    ) { Text(if (working) "Checking" else "Connect to GitHub") }
                    if (BuildConfig.GITHUB_OAUTH_CLIENT_ID.isNotBlank()) {
                        TextButton(
                            enabled = !working && device == null,
                            onClick = {
                                working = true
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { api.startDeviceFlow() } }
                                        .onSuccess { device = it; deviceStatus = "Enter this code on GitHub" }
                                        .onFailure { error = it.message ?: "Could not start sign-in" }
                                    working = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Use device sign-in") }
                    }
                    device?.let { code ->
                        Text("Code: ${code.userCode}", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                        TextButton(
                            onClick = { BrowserHelper.openHttps(context, code.verificationUri) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Open GitHub") }
                        deviceStatus?.let { Text(it, color = colors.textSecondary) }
                    }
                    error?.let { Text(it, color = colors.danger) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
