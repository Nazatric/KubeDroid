package ai.kubedroid.feature.workspace

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.data.VaultStore
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.apksandbox.SpectatorState
import ai.kubedroid.feature.preview.LivePreviewSheet
import ai.kubedroid.core.sandbox.SandboxRuntime
import kotlinx.coroutines.launch

/**
 * M3 workspace, redesigned (device report PART 2): ONE 56dp header row,
 * an authentic OpenCode empty state (centered monospace wordmark + quick
 * chips), the unified bottom composer card with the accent stripe and
 * inline Build/Model/Effort controls, and the streaming chat feed with
 * markdown/tool/thinking cards. Startup failures render as the header
 * banner with Details + Retry — never a process crash.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WorkspaceScreen(
    onOpenSettings: () -> Unit,
    onBackToSetup: () -> Unit,
) {
    val context = LocalContext.current
    val vault = remember { VaultStore(context).vault }
    val viewModel: WorkspaceViewModel = viewModel(
        factory = WorkspaceViewModel.factory(context, vault),
    )
    val state by viewModel.chat.state.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val shellLines by SandboxRuntime.shellLines.collectAsStateWithLifecycle()
    val sandboxState by SandboxRuntime.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var stagedAttachments by remember { mutableStateOf<List<String>>(emptyList()) }
    var menuOpen by remember { mutableStateOf(false) }
    // Read-only Live Spectator (Milestone 5): frames in, nothing injected.
    var spectator by remember { mutableStateOf(SpectatorState()) }

    LaunchedEffect(Unit) {
        if (sandboxState.engine == null) onBackToSetup() else viewModel.start()
    }

    val attachLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                // Attachment staging is best-effort: a ContentResolver
                // failure must never take the screen down.
                runCatching {
                    stagedAttachments = stagedAttachments + viewModel.stageAttachments(uris)
                }
            }
        }
    }

    val opencodeLabel = stringResource(R.string.engine_opencode)
    // P2 B2: hoisted feed state for the composer's scroll-to-bottom.
    val feedListState = androidx.compose.foundation.lazy.rememberLazyListState()
    // P2 B2: mid-reply message queue — flushed the moment the reply
    // ends, or immediately by `Send now` (which aborts the reply).
    var queuedTurn by remember { mutableStateOf<OutgoingTurn?>(null) }
    fun flushQueued() {
        val queued = queuedTurn ?: return
        queuedTurn = null
        viewModel.submit(queued)
    }
    LaunchedEffect(state.streaming, queuedTurn) {
        if (!state.streaming && queuedTurn != null) flushQueued()
    }
    Scaffold(
        topBar = {
            WorkspaceTopBar(
                state = state,
                error = error,
                onMenuClick = { menuOpen = true },
                onRetry = viewModel::retry,
                onDismissError = viewModel::dismissError,
                previewOpen = spectator.surface != SpectatorState.Surface.CLOSED,
                onPreviewClick = {
                    spectator = if (spectator.surface == SpectatorState.Surface.CLOSED) {
                        val pkg = runCatching { ApkPackageManager.runningPackages().firstOrNull() }
                            .getOrNull()
                        val now = System.currentTimeMillis()
                        if (pkg != null) spectator.openApk(pkg, now) else spectator.openLinux(now)
                    } else {
                        spectator.close()
                    }
                },
                onNewChatClick = { viewModel.slashClear() },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding(),
        ) {
            if (state.items.isEmpty()) {
                WorkspaceEmptyState(
                    engineLabel = state.engineLabel,
                    modelSummary = state.selectedModel?.let {
                        shortModelName(it.displayName)
                    } ?: stringResource(R.string.model_pick),
                    onNewTask = { viewModel.slashClear() },
                    onPickFolder = { onOpenSettings() },
                    onSwitchModel = {
                        viewModel.chat.openSheet(WorkspaceUiState.Sheet.MODELS)
                    },
                    modifier = Modifier.weight(1f),
                )
            } else {
                ChatFeed(
                    items = state.items,
                    onRetry = { viewModel.chat.retry() },
                    onToggleThinking = viewModel.chat::toggleThinking,
                    modifier = Modifier.weight(1f),
                    listState = feedListState,
                )
            }
            state.quotaHit?.let { hit ->
                QuotaBar(
                    hit = hit,
                    onSwitch = viewModel::quotaSwitch,
                    onDismiss = viewModel::dismissQuota,
                )
            }
            Composer(
                streaming = state.streaming,
                canSend = state.canSend,
                draftAttachments = stagedAttachments,
                onClearAttachments = { stagedAttachments = emptyList() },
                onAttachClick = { attachLauncher.launch(arrayOf("*/*")) },
                onSend = { text ->
                    // P2 B2: attachments travel as REAL file parts
                    // (AgentEngine.send files -> PromptInput.
                    // FileAttachment) — never a text placeholder.
                    val turn = OutgoingTurn(
                        text = text,
                        attachments = stagedAttachments,
                    )
                    val accepted = viewModel.submit(turn)
                    if (accepted) stagedAttachments = emptyList()
                    accepted
                },
                onStop = viewModel.chat::abort,
                onSlash = { viewModel.chat.openSheet(WorkspaceUiState.Sheet.SLASH) },
                planMode = state.planMode,
                onPlanModeChanged = viewModel.chat::setPlanMode,
                accessLabel = SandboxRuntime.workspaceBind?.second?.let { path ->
                    stringResource(R.string.b2_access_folder) + " · " + path
                } ?: stringResource(R.string.b2_access_full),
                selectedModel = state.selectedModel,
                effort = state.effort,
                onEffortSelected = viewModel.chat::setEffort,
                onModelPillClick = {
                    viewModel.chat.openSheet(WorkspaceUiState.Sheet.MODELS)
                },
                contextPercent = state.contextUsedTokens?.let { used ->
                    state.selectedModel?.contextWindow?.let { window ->
                        if (window > 0) {
                            ((used * 100) / window).toInt().coerceIn(0, 100)
                        } else {
                            null
                        }
                    }
                },
                contextDetail = state.contextUsedTokens?.let { used ->
                    val window = state.selectedModel?.contextWindow
                    if (window != null && window > 0) {
                        "$used / $window tokens"
                    } else {
                        "$used tokens"
                    }
                },
                onCompact = { viewModel.slashCompact() },
                queuedText = queuedTurn?.text,
                onQueue = { text ->
                    queuedTurn = OutgoingTurn(text = text, attachments = stagedAttachments)
                    stagedAttachments = emptyList()
                },
                onSendQueued = {
                    // Send now: interrupt the reply, then the flush
                    // effect dispatches the queued turn.
                    if (state.streaming) viewModel.chat.abort() else flushQueued()
                },
                onScrollToEnd = {
                    val last = state.items.size - 1
                    if (last >= 0) {
                        scope.launch { feedListState.animateScrollToItem(last) }
                    }
                },
            )
        }
    }

    // P2 B1: the Terminal is a dedicated bottom sheet — the permanent
    // `Raw shell` bar above the composer is gone.
    if (state.shellOpen) {
        ModalBottomSheet(
            onDismissRequest = { viewModel.chat.setShellOpen(false) },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            TerminalSheet(
                lines = shellLines,
                onRun = SandboxRuntime::runShell,
                onClose = { viewModel.chat.setShellOpen(false) },
            )
        }
    }

    if (menuOpen) {
        ModalBottomSheet(
            onDismissRequest = { menuOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            WorkspaceMenuSheet(
                workspacePath = "/workspace",
                engineLabel = state.engineLabel,
                onNewTask = {
                    viewModel.slashClear()
                    menuOpen = false
                },
                onSwitchEngine = { engine ->
                    viewModel.switchEngine(engine)
                    menuOpen = false
                },
                onPickFolder = {
                    // Phase C2 mounts the picked folder at /workspace/project.
                    menuOpen = false
                    onOpenSettings()
                },
                onOpenSettings = {
                    menuOpen = false
                    onOpenSettings()
                },
                onOpenTerminal = {
                    menuOpen = false
                    viewModel.chat.setShellOpen(true)
                },
                onClose = { menuOpen = false },
            )
        }
    }

    when (state.sheet) {
        WorkspaceUiState.Sheet.MODELS -> ModalBottomSheet(
            onDismissRequest = { viewModel.chat.openSheet(null) },
            sheetState = rememberModalBottomSheetState(),
        ) {
            ModelSheetContent(
                models = viewModel.chat.visibleModels(),
                selected = state.selectedModel,
                onSelect = viewModel::onModelPicked,
                onClose = { viewModel.chat.openSheet(null) },
                catalogStatus = viewModel.modelCatalogStatus.collectAsStateWithLifecycle().value,
                onRetryCatalog = viewModel::retryModelCatalog,
            )
        }
        WorkspaceUiState.Sheet.SLASH -> ModalBottomSheet(
            onDismissRequest = { viewModel.chat.openSheet(null) },
            sheetState = rememberModalBottomSheetState(),
        ) {
            SlashSheetContent(
                skills = skills,
                onModels = {
                    viewModel.chat.openSheet(WorkspaceUiState.Sheet.MODELS)
                },
                onClear = {
                    viewModel.slashClear()
                    viewModel.chat.openSheet(null)
                },
                onCompact = {
                    viewModel.slashCompact()
                    viewModel.chat.openSheet(null)
                },
                onInit = {
                    viewModel.slashInit()
                    viewModel.chat.openSheet(null)
                },
                onSkill = { _ ->
                    viewModel.chat.openSheet(null)
                },
                onClose = { viewModel.chat.openSheet(null) },
            )
        }
        null -> Unit
    }

    if (spectator.emergency) {
        LaunchedEffect(spectator.frame) {
            kotlinx.coroutines.delay(2_500)
            spectator = spectator.acknowledgeEmergency()
        }
    }

    if (spectator.surface != SpectatorState.Surface.CLOSED) {
        ModalBottomSheet(
            onDismissRequest = { spectator = spectator.close() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            LivePreviewSheet(
                state = spectator,
                onSelectApk = {
                    val pkg = spectator.apkPackage
                        ?: runCatching { ApkPackageManager.runningPackages().firstOrNull() }
                            .getOrNull()
                    if (pkg != null) spectator = spectator.openApk(pkg, System.currentTimeMillis())
                },
                onSelectLinux = { spectator = spectator.openLinux(System.currentTimeMillis()) },
                onFrame = { spectator = spectator.onFrame(System.currentTimeMillis()) },
                onEmergencyStop = {
                    val pkg = spectator.apkPackage
                    val (next, plan) = spectator.emergencyStop()
                    spectator = next
                    viewModel.chat.abort()
                    if (plan.stopApk && pkg != null) {
                        runCatching { ApkPackageManager.stop(pkg) }
                    }
                },
            )
        }
    }
}

/**
 * Authentic OpenCode empty state: centered monospace wordmark, active
 * engine + `/workspace` path in muted monospace, and touchable
 * quick-action chips — a calm focus, not a dead void.
 */
@Composable
private fun WorkspaceEmptyState(
    engineLabel: String,
    modelSummary: String,
    onNewTask: () -> Unit,
    onPickFolder: () -> Unit,
    onSwitchModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // P2 A3: the hero logo follows the ACTIVE ENGINE — OpenCode
        // keeps the REAL official geometric wordmark (anomalyco repo
        // via scripts/svg2vd.py); Claude Code shows the official Claude
        // mark with its own title. Never generic KUBEDROID text.
        val heroIcon = heroIconFor(engineLabel)
        if (heroIcon != null) {
            Image(
                painter = painterResource(heroIcon),
                contentDescription = engineLabel,
                modifier = Modifier.size(72.dp),
            )
        } else {
            Image(
                painter = painterResource(
                    ai.kubedroid.core.design.R.drawable.brand_opencode_wordmark,
                ),
                contentDescription = "OpenCode",
                modifier = Modifier.width(200.dp),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = engineLabel.ifBlank { stringResource(R.string.engine_opencode) },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "/workspace",
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            textAlign = TextAlign.Center,
        )
        Text(
            text = modelSummary,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(
                onClick = onNewTask,
                label = { Text(stringResource(R.string.empty_quick_new_task)) },
            )
            AssistChip(
                onClick = onPickFolder,
                label = { Text(stringResource(R.string.empty_quick_pick_folder)) },
            )
            AssistChip(
                onClick = onSwitchModel,
                label = { Text(stringResource(R.string.empty_quick_switch_model)) },
            )
        }
    }
}

/**
 * Phase C1 inline quota bar: "Limit reached on <A> — Switch to <B> &
 * Continue". Candidates continue the SAME conversation (full history
 * lives in the engine session).
 */
@Composable
private fun QuotaBar(
    hit: QuotaHit,
    onSwitch: (ai.kubedroid.core.agentbridge.ModelRef) -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.quota_bar_title, hit.failedModel),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        painter = painterResource(ai.kubedroid.core.design.R.drawable.x),
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                for (candidate in hit.candidates) {
                    AssistChip(
                        onClick = { onSwitch(candidate) },
                        label = {
                            Text(
                                text = candidate.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
        }
    }
}
