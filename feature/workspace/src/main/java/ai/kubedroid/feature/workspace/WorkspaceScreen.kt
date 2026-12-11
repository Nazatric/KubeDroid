package ai.kubedroid.feature.workspace

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.kubedroid.core.data.VaultStore
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.apksandbox.SpectatorState
import ai.kubedroid.feature.preview.LivePreviewSheet
import ai.kubedroid.core.sandbox.SandboxRuntime
import kotlinx.coroutines.launch

/**
 * M3 workspace: expressive top bar (engine pills, model sheet, effort,
 * build/plan), streaming chat feed with thinking/tool/error cards,
 * composer with attachment copier and send/stop morph, slash sheet, and the
 * collapsible raw-shell drawer bound to the live container.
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
    val engineError by viewModel.engineError.collectAsStateWithLifecycle()
    val shellLines by SandboxRuntime.shellLines.collectAsStateWithLifecycle()
    val sandboxState by SandboxRuntime.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var stagedAttachments by remember { mutableStateOf<List<String>>(emptyList()) }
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
                stagedAttachments = stagedAttachments + viewModel.stageAttachments(uris)
            }
        }
    }

    Scaffold(
        topBar = {
            WorkspaceTopBar(
                state = state,
                engineError = engineError,
                onEngineSelected = viewModel::switchEngine,
                onModelsClick = { viewModel.chat.openSheet(WorkspaceUiState.Sheet.MODELS) },
                onEffortSelected = viewModel.chat::setEffort,
                onPlanModeChanged = viewModel.chat::setPlanMode,
                onSettingsClick = onOpenSettings,
                previewOpen = spectator.surface != SpectatorState.Surface.CLOSED,
                onPreviewClick = {
                    spectator = if (spectator.surface == SpectatorState.Surface.CLOSED) {
                        val pkg = ApkPackageManager.runningPackages().firstOrNull()
                        val now = System.currentTimeMillis()
                        if (pkg != null) spectator.openApk(pkg, now) else spectator.openLinux(now)
                    } else {
                        spectator.close()
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding(),
        ) {
            ChatFeed(
                items = state.items,
                onRetry = { viewModel.chat.retry() },
                onToggleThinking = viewModel.chat::toggleThinking,
                modifier = Modifier.weight(1f),
            )
            Composer(
                streaming = state.streaming,
                canSend = state.canSend,
                draftAttachments = stagedAttachments,
                onClearAttachments = { stagedAttachments = emptyList() },
                onAttachClick = { attachLauncher.launch(arrayOf("*/*")) },
                onSend = { text ->
                    val turn = OutgoingTurn(
                        text = buildString {
                            append(text)
                            for (path in stagedAttachments) {
                                append("\n[attachment: ")
                                append(path)
                                append(']')
                            }
                        },
                        attachments = stagedAttachments,
                    )
                    val accepted = viewModel.chat.send(turn)
                    if (accepted) stagedAttachments = emptyList()
                    accepted
                },
                onStop = viewModel.chat::abort,
                onSlash = { viewModel.chat.openSheet(WorkspaceUiState.Sheet.SLASH) },
            )
            RawShellDrawer(
                open = state.shellOpen,
                lines = shellLines,
                onToggle = viewModel.chat::setShellOpen,
                onRun = SandboxRuntime::runShell,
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
                onSelect = viewModel.chat::selectModel,
                onClose = { viewModel.chat.openSheet(null) },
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
                onSkill = { skill ->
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
                        ?: ApkPackageManager.runningPackages().firstOrNull()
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
