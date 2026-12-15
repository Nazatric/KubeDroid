package ai.kubedroid.feature.workspace

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.agentbridge.SharedBrainSync
import ai.kubedroid.core.sandbox.GuestSession
import ai.kubedroid.core.sandbox.InboxAttach
import ai.kubedroid.core.sandbox.McpEndpoint
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.core.sandbox.TerminalSessionStore
import ai.kubedroid.core.sandbox.TerminalTabKind
import ai.kubedroid.core.sandbox.TerminalTabs
import ai.kubedroid.core.terminal.KeysRowState
import ai.kubedroid.core.terminal.QuickBarKeys
import ai.kubedroid.core.terminal.TerminalCanvas
import ai.kubedroid.core.terminal.TerminalInputBridge
import ai.kubedroid.core.terminal.TerminalSession
import ai.kubedroid.core.terminal.TerminalSessionService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Multi-tab terminal workspace: OpenCode / Claude Code / Codex / Ubuntu
 * Shell pills over the shared Shroot environment. Tabs stay alive while
 * hidden (the PTY readers keep pumping); opening retries until the guest
 * session is up; first-tap agent installs run visibly in the tab.
 *
 * Bottom chrome: quick-bar pills (leader sequences, attach, copy) and the
 * toggleable ⌨ Keys row. The foreground [TerminalSessionService] tracks
 * the active tab and flips to the "Agent waiting for input" notification
 * once the guest goes quiet.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TerminalWorkspace(modifier: Modifier = Modifier) {
    val sandboxState by SandboxRuntime.state.collectAsStateWithLifecycle()
    // Process-scoped: navigation to Settings must re-attach to the live
    // PTYs, never reset ids or re-spawn (`pty already running: term-1`).
    val store = TerminalSessionStore.global
    val tabs by store.tabs.collectAsStateWithLifecycle()
    val activeId by store.activeId.collectAsStateWithLifecycle()
    val inputBridge = remember { TerminalInputBridge() }
    var pickerOpen by remember { mutableStateOf(false) }
    var keysVisible by remember { mutableStateOf(false) }
    var copyOpen by remember { mutableStateOf(false) }
    var chromeError by remember { mutableStateOf<String?>(null) }
    val keysState = remember { KeysRowState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val engine = sandboxState.engine

    val labels = mapOf(
        TerminalTabKind.OPENCODE to labelFor(TerminalTabKind.OPENCODE),
        TerminalTabKind.CLAUDE to labelFor(TerminalTabKind.CLAUDE),
        TerminalTabKind.CODEX to labelFor(TerminalTabKind.CODEX),
        TerminalTabKind.UBUNTU_SHELL to labelFor(TerminalTabKind.UBUNTU_SHELL),
    )
    val icons = mapOf(
        TerminalTabKind.OPENCODE to DesignR.drawable.brand_opencode,
        TerminalTabKind.CLAUDE to DesignR.drawable.brand_claude,
        TerminalTabKind.CODEX to DesignR.drawable.brand_openai,
        TerminalTabKind.UBUNTU_SHELL to DesignR.drawable.terminal,
    )

    fun openTab(kind: TerminalTabKind) {
        val id = store.addTab(kind)
        scope.launch {
            // Ordering lives in openTabFlow (unit-tested): MCP config on
            // disk first, then EVERY attempt ensures the guest session +
            // Xvfb :1 exist BEFORE the PTY spawn so OpenCode never boots
            // into `No DISPLAY … set` (device bug 00:00–00:02).
            openTabFlow(
                store = store,
                id = id,
                kind = kind,
                ensureReady = { SandboxRuntime.ensureGuestSession() },
                mcpGate = { awaitMcpSynced(kind) },
                currentEngine = { SandboxRuntime.state.value.engine },
                spawn = { engine -> TerminalTabs.open(kind, engine, rows = 24, cols = 80) },
                onSpawnError = { attempt, failure ->
                    if (attempt >= 3) {
                        store.setError(id, failure.message ?: "spawn failed")
                    }
                },
            )
        }
    }

    fun closeTab(id: Long) {
        val tab = store.closeTab(id) ?: return
        scope.launch { runCatching { tab.session?.close() } }
        if (store.tabs.value.isEmpty()) TerminalSessionService.stop(context)
    }

    // Default landing tab: OpenCode, once the engine is attached.
    LaunchedEffect(engine) {
        if (engine != null && tabs.isEmpty()) openTab(TerminalTabKind.OPENCODE)
    }

    val active = tabs.firstOrNull { it.id == activeId }

    // Foreground notification: active-tab title on open/switch, then an
    // idle flip after 20s without guest output (and teardown once every
    // session is gone).
    LaunchedEffect(activeId, active?.session) {
        val tab = active ?: return@LaunchedEffect
        val session = tab.session ?: return@LaunchedEffect
        val title = labels.getValue(tab.kind)
        val icon = icons.getValue(tab.kind)
        TerminalSessionService.update(context, title, idle = false, iconRes = icon)
        var lastIdle: Boolean? = null
        while (true) {
            delay(10_000)
            if (tabs.none { it.session?.isRunning?.value == true }) {
                TerminalSessionService.stop(context)
                return@LaunchedEffect
            }
            val idle = session.isRunning.value && session.idleMs() >= 20_000
            if (idle != lastIdle) {
                lastIdle = idle
                TerminalSessionService.update(context, title, idle = idle, iconRes = icon)
            }
        }
    }

    LaunchedEffect(chromeError) {
        if (chromeError != null) {
            delay(4_000)
            chromeError = null
        }
    }

    fun attachUri(uri: Uri) {
        scope.launch {
            runCatching {
                // Cold-launch safety: the guest must exist before the
                // inbox write (device bug 00:32: picker returned to a
                // dead session and NOTHING was inserted — silently).
                SandboxRuntime.ensureGuestSession()
                val name = queryDisplayName(context.contentResolver, uri) ?: "attach"
                val path = doAttach(context.contentResolver, uri)
                val target = tabs.firstOrNull { it.id == activeId }?.session
                    ?: error("no active terminal tab")
                val payload = target.formatPaste("@$path ")
                target.writeText(payload)
                android.widget.Toast.makeText(
                    context,
                    "Attached $name",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }.onFailure { failure ->
                // Never fail silently: exact error on the chrome line
                // AND a toast (device bug 00:32–00:36).
                val message = failure.message ?: "attach failed"
                chromeError = message
                android.widget.Toast.makeText(
                    context,
                    message,
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val activeSession = active?.session

    var oauthUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(activeSession) {
        val session = activeSession
        oauthUrl = null
        if (session == null) return@LaunchedEffect
        session.authUrlUpdates().collect { found ->
            if (found != null) oauthUrl = found
        }
    }
    val attachLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) attachUri(uri) }

    fun onPill(pill: QuickPill) {
        val session = activeSession
        when (pill) {
            QuickPill.KEYS -> keysVisible = !keysVisible
            QuickPill.ATTACH -> attachLauncher.launch(arrayOf("*/*"))
            QuickPill.COPY -> if (session != null) copyOpen = true
            else -> {
                if (session == null) return
                val sequence = when (pill) {
                    QuickPill.MODELS -> QuickBarKeys.MODELS
                    QuickPill.CONNECT -> QuickBarKeys.slashCommand("connect")
                    // Shift+Tab cycles agents — plain Tab does not
                    // (RESEARCH: Build/Plan = `\x1b[Z`).
                    QuickPill.BUILD_PLAN -> QuickBarKeys.SHIFT_TAB
                    QuickPill.THINKING -> QuickBarKeys.THINKING
                    QuickPill.COMMANDS -> QuickBarKeys.PALETTE
                    QuickPill.SESSIONS -> QuickBarKeys.SESSIONS
                    else -> return
                }
                // Wipe leftover IME text FIRST — otherwise a stale
                // buffer flushes after the injection and the TUI gets
                // the command twice (device bug 00:12: `/connect`
                // double-typed into the Connect dialog's Search).
                inputBridge.clearPendingInput()
                scope.launch { runCatching { session.writeText(sequence) } }
            }
        }
    }

    // imePadding keeps the ⌨ pill + quick bar above the soft keyboard;
    // navigationBarsPadding lifts them off the gesture bar.
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        // Tab pills + add button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                TabPill(
                    label = labels.getValue(tab.kind),
                    selected = tab.id == activeId,
                    onClick = { store.setActive(tab.id) },
                    onClose = if (tabs.size > 1) ({ closeTab(tab.id) }) else null,
                )
            }
            TextButton(onClick = { pickerOpen = true }) {
                Text(stringResource(R.string.terminal_tab_new), style = MaterialTheme.typography.labelLarge)
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when {
                active == null -> Text(
                    text = stringResource(R.string.terminal_no_tabs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )

                active.session == null && active.error == null -> Text(
                    text = stringResource(R.string.terminal_starting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )

                active.session == null -> Text(
                    text = stringResource(R.string.terminal_error, active.error ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp),
                )

                else -> TerminalCanvas(
                    // TerminalTab lives in :core:sandbox — no cross-module
                    // smart cast; the branches above prove non-null.
                    session = active.session
                        ?: error("active tab lost its session mid-composition"),
                    modifier = Modifier.fillMaxSize(),
                    bridge = inputBridge,
                    onOpenUrl = { url ->
                        if (!openUrl(context, url)) {
                            chromeError =
                                context.getString(R.string.terminal_url_failed)
                        }
                    },
                )
            }
            // Floating OAuth chip — a device-flow URL on screen gets
            // one-tap open + paste-the-code, dismissible once handled.
            oauthUrl?.let { url ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    shadowElevation = 4.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                if (!openUrl(context, url)) {
                                    chromeError = context.getString(
                                        R.string.terminal_url_failed,
                                    )
                                }
                            },
                        ) {
                            Text(stringResource(R.string.terminal_oauth_open))
                        }
                        TextButton(
                            onClick = {
                                val code = clipboard.getText()?.text
                                if (!code.isNullOrEmpty()) {
                                    activeSession?.let { session ->
                                        val payload = session.formatPaste(code)
                                        scope.launch { session.writeText(payload) }
                                    }
                                    oauthUrl = null
                                }
                            },
                        ) {
                            Text(stringResource(R.string.terminal_oauth_paste))
                        }
                        TextButton(onClick = { oauthUrl = null }) {
                            Text(stringResource(R.string.terminal_oauth_dismiss))
                        }
                    }
                }
            }
        }

        chromeError?.let { message ->
            Text(
                text = stringResource(R.string.terminal_chrome_error, message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }

        TerminalQuickBar(
            onPill = ::onPill,
            keysVisible = keysVisible,
            onToggleKeyboard = { inputBridge.toggle() },
            keyboardVisible = inputBridge.keyboardVisible,
        )

        if (keysVisible && activeSession != null) {
            val session = activeSession
            TerminalKeysRow(
                state = keysState,
                applicationCursor = { session.applicationCursorKeys() },
                onSequence = { sequence ->
                    scope.launch { runCatching { session.writeText(sequence) } }
                },
                onPaste = {
                    val pasted = clipboard.getText()?.text
                    if (!pasted.isNullOrEmpty()) {
                        val payload = session.formatPaste(pasted)
                        scope.launch { runCatching { session.writeText(payload) } }
                    }
                },
            )
        }
    }

    if (copyOpen && activeSession != null) {
        val session = activeSession
        TerminalCopySheet(
            session = session,
            onCopyAll = { transcript ->
                clipboard.setText(AnnotatedString(transcript))
                copyOpen = false
            },
            onDismiss = { copyOpen = false },
        )
    }

    if (pickerOpen) {
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { pickerOpen = false },
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TerminalTabKind.entries.forEach { kind ->
                    TextButton(
                        onClick = {
                            pickerOpen = false
                            openTab(kind)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(labels.getValue(kind), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

/**
 * +Attach transport: read the picked document on the host, land it in the
 * guest's `/workspace/inbox` over a throwaway `base64 -d` pipe child
 * (sessiond's OP_WRITE is UTF-8 text — base64 keeps binaries intact), and
 * return the final guest path for the `@path` mention.
 */
private suspend fun doAttach(resolver: ContentResolver, uri: Uri): String {
    val engine = SandboxRuntime.state.value.engine ?: error("sandbox not up")
    val guest = GuestSession.activeFor(engine) ?: error("session not up")
    val safe = InboxAttach.sanitize(queryDisplayName(resolver, uri) ?: "attach")
    val bytes = readCapped(resolver, uri, InboxAttach.MAX_BYTES)
    val pathResult = guest.exec(InboxAttach.uniquePathScript(safe), 10_000)
    if (!pathResult.succeeded) error("inbox not writable")
    val path = pathResult.output.trim().lines().lastOrNull()?.trim().orEmpty()
        .ifEmpty { "${InboxAttach.DIR}/$safe" }
    val child = "attach-${System.nanoTime()}"
    guest.spawnProcess(child, listOf("sh", "-c", "base64 -d > \"$1\"", "sh", path))
    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
    InboxAttach.chunkB64(b64).forEach { chunk ->
        guest.writeTo(child, chunk.toByteArray(Charsets.UTF_8))
    }
    guest.closeChildStdin(child)
    // Prove the bytes landed — the picker must never report success on
    // a missing file (device bug 00:32: silent no-op).
    val verify = guest.exec("test -f \"$path\" && echo Landed", 10_000)
    if (!verify.succeeded || "Landed" !in verify.output) {
        error("file did not land in guest inbox")
    }
    return path
}

private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? =
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
    }

private fun querySize(resolver: ContentResolver, uri: Uri): Long? =
    resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) cursor.getLong(index) else null
    }

private fun readCapped(resolver: ContentResolver, uri: Uri, cap: Long): ByteArray {
    val known = querySize(resolver, uri)
    if (known != null && known > cap) error("file too large (8 MB max)")
    val stream = resolver.openInputStream(uri) ?: error("cannot read file")
    return stream.use { input ->
        val buffer = ByteArray(64 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > cap) error("file too large (8 MB max)")
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    }
}

@Composable
private fun TabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onClose: (() -> Unit)?,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (onClose != null) {
                Text(
                    text = "\u00d7",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .clickable(onClick = onClose)
                        .padding(start = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun labelFor(kind: TerminalTabKind): String = stringResource(
    when (kind) {
        TerminalTabKind.OPENCODE -> R.string.terminal_tab_opencode
        TerminalTabKind.CLAUDE -> R.string.terminal_tab_claude
        TerminalTabKind.CODEX -> R.string.terminal_tab_codex
        TerminalTabKind.UBUNTU_SHELL -> R.string.terminal_tab_shell
    },
)

/**
 * Chrome Custom Tabs for tappable URLs (fallback: plain ACTION_VIEW).
 * Returns false only when the device has no browser at all — the caller
 * surfaces that on the chrome error line.
 */
/**
 * Blocks (bounded) until SharedBrainSync has written THIS boot's live
 * MCP endpoint into both agent configs. Called before spawning the
 * opencode/claude tabs; other kinds pass instantly. No endpoint yet →
 * nothing to wait for.
 */
internal suspend fun awaitMcpSynced(kind: TerminalTabKind, timeoutMs: Long = 15_000) {
    if (kind != TerminalTabKind.OPENCODE && kind != TerminalTabKind.CLAUDE) return
    val url = McpEndpoint.url ?: return
    val token = McpEndpoint.token ?: return
    SharedBrainSync.awaitSynced("$url|$token", timeoutMs)
}

private fun openUrl(context: Context, url: String): Boolean {
    val customTabs = runCatching {
        CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
    }.isSuccess
    if (customTabs) return true
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }.isSuccess
}
