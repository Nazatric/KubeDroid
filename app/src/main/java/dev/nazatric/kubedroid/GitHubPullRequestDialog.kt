package dev.nazatric.kubedroid

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun GitHubPullRequestDialog(tokenStore: GitHubTokenStore, onDismiss: () -> Unit) {
    val colors = WorkspaceThemeColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var owner by remember { mutableStateOf("") }
    var repository by remember { mutableStateOf("") }
    var head by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var url by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Create pull request") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(owner, { owner = it }, Modifier.fillMaxWidth(), label = { Text("Repository owner") }, singleLine = true)
                OutlinedTextField(repository, { repository = it }, Modifier.fillMaxWidth(), label = { Text("Repository") }, singleLine = true)
                OutlinedTextField(head, { head = it }, Modifier.fillMaxWidth(), label = { Text("Source branch") }, singleLine = true)
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Title") }, singleLine = true)
                OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth().heightIn(min = 72.dp), label = { Text("Description") })
                message?.let { Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall) }
                url?.let { TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } }) { Text("Open pull request") } }
            }
        },
        confirmButton = {
            Button(
                enabled = !working && owner.isNotBlank() && repository.isNotBlank() && head.isNotBlank() && title.isNotBlank(),
                onClick = {
                    working = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                GitHubApi().createPullRequest(
                                    tokenStore.read().orEmpty(), owner.trim(), repository.trim(), title.trim(), body.trim(), head.trim(),
                                )
                            }
                        }
                        working = false
                        result.onSuccess { message = "Pull request #${it.number} created"; url = it.url }
                            .onFailure { message = it.message ?: "GitHub could not create the pull request" }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (working) "Creating" else "Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") } },
    )
}
