package ai.kubedroid.feature.settings

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.GuestSession
import ai.kubedroid.core.sandbox.SandboxRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource

/**
 * GitHub (Part 2): 1-tap `gh auth login` device-code flow — the guest
 * runs the REAL gh device flow, the one-time code is copyable here,
 * Open Browser jumps to github.com/login/device, and `gh auth status`
 * is the verification source of truth (Sign Out runs `gh auth logout`).
 * gh itself is installed on first use from the pinned official
 * arm64 release (verified via api.github.com: v2.107.0).
 */
@Composable
internal fun GitHubContent() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var report by remember {
        mutableStateOf(GitHubAuth.StatusReport(GitHubAuth.Status.UNKNOWN))
    }
    var deviceCode by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var flowError by remember { mutableStateOf<String?>(null) }

    suspend fun probe() {
        report = withContext(Dispatchers.IO) { probeAuthStatus() }
    }

    LaunchedEffect(Unit) { probe() }

    fun signIn() {
        if (busy) return
        busy = true
        flowError = null
        deviceCode = null
        scope.launch {
            val ok = withContext(Dispatchers.IO) { startDeviceFlow() }
            if (ok != null) {
                flowError = ok
                busy = false
                return@launch
            }
            // Poll the device-flow log for the code and gh for success
            // (bounded 3 min; breaks on success or a missing gh).
            var signedIn = false
            for (attempt in 0 until 180) {
                delay(1_000)
                val status = withContext(Dispatchers.IO) { probeAuthStatus() }
                if (status.status == GitHubAuth.Status.AUTHED) {
                    report = status
                    signedIn = true
                    break
                }
                if (deviceCode == null) {
                    val code = withContext(Dispatchers.IO) { readFlowLog() }
                    if (code != null) deviceCode = code
                }
                if (status.status == GitHubAuth.Status.GH_MISSING) break
                if (attempt == 179 && !signedIn && deviceCode == null) {
                    flowError = context.getString(R.string.gh_flow_timeout)
                }
            }
            withContext(Dispatchers.IO) { probe() }
            busy = false
        }
    }

    fun signOut() {
        scope.launch {
            withContext(Dispatchers.IO) { logout() }
            probe()
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(DesignR.drawable.brand_github),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.gh_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = when (report.status) {
                            GitHubAuth.Status.AUTHED -> stringResource(
                                R.string.gh_signed_in_as,
                                report.account ?: "github.com",
                            )
                            GitHubAuth.Status.SIGNED_OUT ->
                                stringResource(R.string.gh_signed_out)
                            GitHubAuth.Status.GH_MISSING ->
                                stringResource(R.string.gh_missing)
                            GitHubAuth.Status.UNKNOWN ->
                                stringResource(R.string.gh_checking)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when (report.status) {
                            GitHubAuth.Status.AUTHED ->
                                MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            when (report.status) {
                GitHubAuth.Status.AUTHED -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { signOut() }) {
                            Text(
                                text = stringResource(R.string.gh_sign_out),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                GitHubAuth.Status.GH_MISSING -> {
                    TextButton(onClick = { signIn() }, enabled = !busy) {
                        Text(stringResource(R.string.gh_install))
                    }
                }

                else -> {
                    Spacer(Modifier.size(10.dp))
                    TextButton(onClick = { signIn() }, enabled = !busy) {
                        Text(
                            text = stringResource(
                                if (busy) R.string.gh_verifying else R.string.gh_sign_in,
                            ),
                        )
                    }
                }
            }

            deviceCode?.let { code ->
                Spacer(Modifier.size(10.dp))
                Text(
                    text = stringResource(R.string.gh_code_label),
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = code,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(code))
                        Toast.makeText(
                            context,
                            context.getString(R.string.gh_code_copied),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }) {
                        Text(stringResource(R.string.gh_copy_code))
                    }
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://github.com/login/device"),
                                ),
                            )
                        }.onFailure {
                            flowError = context.getString(R.string.gh_browser_failed)
                        }
                    }) {
                        Text(stringResource(R.string.gh_open_browser))
                    }
                }
            }

            flowError?.let { message ->
                Spacer(Modifier.size(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    // Refresh the verified state when the screen re-opens after the
    // user completed the browser flow elsewhere.
    LaunchedEffect(busy) {
        if (!busy && report.status != GitHubAuth.Status.AUTHED) probe()
    }
}

// ---------------------------------------------------------------- transport

private fun guest(): GuestSession? =
    SandboxRuntime.state.value.engine?.let { GuestSession.activeFor(it) }

private suspend fun probeAuthStatus(): GitHubAuth.StatusReport {
    val g = guest() ?: return GitHubAuth.StatusReport(GitHubAuth.Status.UNKNOWN)
    val result = runCatching { g.exec("gh auth status 2>&1", 8_000) }.getOrNull()
        ?: return GitHubAuth.StatusReport(GitHubAuth.Status.UNKNOWN)
    return GitHubAuth.parseStatus(result.output, result.exitCode)
}

private suspend fun readFlowLog(): String? {
    val g = guest() ?: return null
    val result = runCatching { g.exec("cat /tmp/kd_gh_login.log 2>/dev/null", 5_000) }
        .getOrNull() ?: return null
    return GitHubAuth.parseDeviceCode(result.output)
}

/**
 * Installs gh when missing (pinned official arm64 tarball) and starts
 * the REAL device flow in a background guest child, teeing its output
 * to `/tmp/kd_gh_login.log` for the code parser. Returns an error
 * message, or null once the flow is running.
 */
private suspend fun startDeviceFlow(): String? {
    val g = guest() ?: return "sandbox not up"
    val ensureGh = listOf(
        "command -v gh >/dev/null 2>&1 || {",
        "  echo 'installing gh…';",
        "  cd /tmp || exit 1;",
        "  curl -fsSL --max-time 120 -o gh.tgz \\",
        "    https://github.com/cli/cli/releases/download/v2.107.0/gh_2.107.0_linux_arm64.tar.gz || exit 1;",
        "  tar -xzf gh.tgz || exit 1;",
        "  cp gh_2.107.0_linux_arm64/bin/gh /usr/local/bin/gh || exit 1;",
        "}",
        "gh --version",
    ).joinToString("\n")
    val installed = runCatching { g.exec(ensureGh, 150_000) }.getOrNull()
        ?: return "cannot reach sandbox"
    if (!installed.succeeded) {
        return installed.output.trim().lines().lastOrNull()
            ?.take(160) ?: "gh install failed"
    }
    val script = listOf(
        "rm -f /tmp/kd_gh_login.log",
        // `yes ""` answers gh's interactive confirmations with defaults;
        // --web prints the one-time code then waits for the browser.
        "yes '' | gh auth login --hostname github.com --git-protocol https --web",
        " 2>&1 | tee /tmp/kd_gh_login.log",
    ).joinToString(" ")
    val started = runCatching {
        g.spawnProcess("gh-login", listOf("sh", "-c", script))
    }.isSuccess
    return if (started) null else "could not start gh auth login"
}

private suspend fun logout() {
    val g = guest() ?: return
    runCatching {
        g.exec("yes '' | gh auth logout --hostname github.com 2>&1", 15_000)
    }
}
