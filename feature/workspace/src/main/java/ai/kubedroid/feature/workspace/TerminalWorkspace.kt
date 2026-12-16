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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import ai.kubedroid.core.data.settingsRepository
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.GuestSession
import ai.kubedroid.core.sandbox.InboxAttach
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.core.sandbox.TerminalSessionStore
import ai.kubedroid.core.sandbox.TerminalTabKind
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
internal fun TerminalWorkspace(
    modifier: Modifier = Modifier,
    tabsController: TabController,
) {
    val sandboxState by SandboxRuntime.state.collectAsStateWithLifecycle()
    // Process-scoped: navigation to Settings must re-attach to the live
    // PTYs, never reset ids or re-spawn (`pty already running: term-1`).
    val store = TerminalSessionStore.global
    val tabs by store.tabs.collectAsStateWithLifecycle()
    val activeId by store.activeId.collectAsStateWithLifecycle()
    val inputBridge = remember { TerminalInputBridge() }
    var keysVisible by remember { mutableStateOf(false) }
    var copyOpen by remember { mutableStateOf(false) }
    var chromeError by remember { mutableStateOf<String?>(null) }
    val keysState = remember { KeysRowState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Part 2 toggles from Appearance & Terminal.
    val settingsRepo = remember { context.settingsRepository() }
    val settings by settingsRepo.settings.collectAsStateWithLifecycle(
        initialValue = ai.kubedroid.core.data.SettingsDefaults.defaultSettings(),
    )
    val hapticView = androidx.compose.ui.platform.LocalView.current
    fun tapFeedback() {
        if (settings.hapticsEnabled) {
            hapticView.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
        }
    }
    val clipboard = LocalClipboardManager.current
    val engine = sandboxState.engine

    val labels = mapOf(
        TerminalTabKind.OPENCODE to labelFor(TerminalTabKind.OPENCODE),
        TerminalTabKind.OPENCODE_UPDATE to labelFor(TerminalTabKind.OPENCODE),
        TerminalTabKind.CLAUDE to labelFor(TerminalTabKind.CLAUDE),
        TerminalTabKind.CODEX to labelFor(TerminalTabKind.CODEX),
        TerminalTabKind.ANTIGRAVITY to labelFor(TerminalTabKind.ANTIGRAVITY),
        TerminalTabKind.UBUNTU_SHELL to labelFor(TerminalTabKind.UBUNTU_SHELL),
    )
    // Default landing tab: OpenCode, once the engine is attached.
    LaunchedEffect(engine) {
        if (engine != null && tabs.isEmpty()) tabsController.open(TerminalTabKind.OPENCODE)
    }

    val active = tabs.firstOrNull { it.id == activeId }

    // Foreground notification: active-tab title on open/switch, then an
    // idle flip after 20s without guest output (and teardown once every
    // session is gone).
    LaunchedEffect(activeId, active?.session, settings.idleNotification) {
        val tab = active ?: return@LaunchedEffect
        val session = tab.session ?: return@LaunchedEffect
        val title = labels.getValue(tab.kind)
        TerminalSessionService.update(context, title, idle = false)
        var lastIdle: Boolean? = null
        while (true) {
            delay(10_000)
            if (tabs.none { it.session?.isRunning?.value == true }) {
                TerminalSessionService.stop(context)
                return@LaunchedEffect
            }
            val idle = session.isRunning.value && session.idleMs() >= 20_000
            // Part 2: the "Agent waiting for input" flip is optional
            // (Appearance & Terminal → Agent-idle notification).
            val effectiveIdle = idle && settings.idleNotification
            if (effectiveIdle != lastIdle) {
                lastIdle = effectiveIdle
                TerminalSessionService.update(context, title, idle = effectiveIdle)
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
        tapFeedback()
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
                // Modal guard (device bug 4): Connect / Models /
                // Sessions clear the IME buffer, send Esc first with a
                // ~40ms pause, then the real sequence — a literal
                // `/connect` can never land inside an already-open
                // modal. Every pill still wipes stale IME text first
                // (device bug 00:12: `/connect` double-typed into the
                // Connect dialog's Search).
                val guard = pill == QuickPill.MODELS ||
                    pill == QuickPill.CONNECT ||
                    pill == QuickPill.SESSIONS
                scope.launch {
                    runCatching {
                        QuickBarKeys.dispatch(
                            sequence = sequence,
                            guard = guard,
                            clearIme = { inputBridge.clearPendingInput() },
                            write = { session.writeText(it) },
                            pause = { delay(it) },
                        )
                    }
                }
                if (pill == QuickPill.THINKING) {
                    // `variant.cycle` (Ctrl+T) is a silent no-op when
                    // the model ships a single variant — say so out
                    // loud instead of a dead button (device bug 5).
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.terminal_pill_thinking_hint),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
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
            onToggleKeyboard = {
                tapFeedback()
                inputBridge.toggle()
            },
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
internal fun labelFor(kind: TerminalTabKind): String = stringResource(
    when (kind) {
        TerminalTabKind.OPENCODE,
        TerminalTabKind.OPENCODE_UPDATE -> R.string.terminal_tab_opencode
        TerminalTabKind.CLAUDE -> R.string.terminal_tab_claude
        TerminalTabKind.CODEX -> R.string.terminal_tab_codex
        TerminalTabKind.ANTIGRAVITY -> R.string.terminal_tab_antigravity
        TerminalTabKind.UBUNTU_SHELL -> R.string.terminal_tab_shell
    },
)

/** Brand icon per tab kind (top bar pills + drawer rows). */
internal fun iconFor(kind: TerminalTabKind): Int = when (kind) {
    TerminalTabKind.OPENCODE,
    TerminalTabKind.OPENCODE_UPDATE -> DesignR.drawable.brand_opencode
    TerminalTabKind.CLAUDE -> DesignR.drawable.brand_claude
    TerminalTabKind.CODEX -> DesignR.drawable.brand_openai
    TerminalTabKind.ANTIGRAVITY -> DesignR.drawable.brand_antigravity
    TerminalTabKind.UBUNTU_SHELL -> DesignR.drawable.terminal
}

/**
 * Chrome Custom Tabs for tappable URLs (fallback: plain ACTION_VIEW).
 * Returns false only when the device has no browser at all — the caller
 * surfaces that on the chrome error line.
 */
private fun openUrl(context: Context, url: String): Boolean {
    val customTabs = runCatching {
        CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
    }.isSuccess
    if (customTabs) return true
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }.isSuccess
}
