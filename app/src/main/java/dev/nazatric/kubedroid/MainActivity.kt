package dev.nazatric.kubedroid

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeDefaults
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.rememberHazeState
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import dev.nazatric.kubedroid.agent.mcp.McpWorkspaceTools
import dev.nazatric.kubedroid.runtime.service.LoopbackMcpHttpServer
import dev.nazatric.kubedroid.core.agent.AgentBatchCheckResult
import dev.nazatric.kubedroid.core.agent.AgentInstallProbe
import dev.nazatric.kubedroid.core.agent.AgentManager
import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.agent.acp.AcpSlashCommand
import dev.nazatric.kubedroid.core.agent.AgentId
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.agent.WorkspaceSession
import dev.nazatric.kubedroid.core.agent.WorkspaceStateStore
import dev.nazatric.kubedroid.core.agent.ProjectWorkspace
import dev.nazatric.kubedroid.core.agent.GitCommandExecutor
import dev.nazatric.kubedroid.core.agent.WorkspaceGit
import dev.nazatric.kubedroid.core.agent.ProviderKeyVault
import dev.nazatric.kubedroid.core.runtime.LinuxDistro
import dev.nazatric.kubedroid.core.runtime.LinuxRuntimeScriptsSynchronizer
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentController
import dev.nazatric.kubedroid.core.runtime.GitWorktreeManager
import dev.nazatric.kubedroid.core.runtime.LinuxEnvironmentState
import dev.nazatric.kubedroid.core.runtime.RuntimeLifecycleState
import dev.nazatric.kubedroid.core.runtime.RuntimeServiceClient
import dev.nazatric.kubedroid.core.runtime.RuntimeSnapshot
import dev.nazatric.kubedroid.core.runtime.DiagnosticLogManager
import dev.nazatric.kubedroid.core.terminal.TerminalSessionManager
import dev.nazatric.kubedroid.core.terminal.TerminalColorSchemes
import dev.nazatric.kubedroid.core.terminal.WorkspaceTerminal
import dev.nazatric.kubedroid.core.ui.WorkspaceEmptyState
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceModePill
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceTheme
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable
import dev.nazatric.kubedroid.gui.GuiDesktopController
import dev.nazatric.kubedroid.gui.ScreenPreview
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

class MainActivity : ComponentActivity() {
    private lateinit var runtimeClient: RuntimeServiceClient
    private lateinit var terminalSessions: TerminalSessionManager
    private lateinit var linuxEnvironment: LinuxEnvironmentController
    private lateinit var diagnosticLogManager: DiagnosticLogManager
    private var mcpHttpServer: LoopbackMcpHttpServer? = null
    private val enabledPhoneTools = AtomicReference<Set<String>>(emptySet())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashRecoveryRecorder.install(filesDir)
        val diagnosticPreferences = getSharedPreferences(PREFERENCES_FILE, 0)
        diagnosticLogManager = DiagnosticLogManager(
            applicationContext,
            isEnabled = { diagnosticPreferences.getBoolean(DIAGNOSTIC_LOGGING_ENABLED, false) },
        )
        enableEdgeToEdge()
        runtimeClient = RuntimeServiceClient(this)
        runtimeClient.connectIfRunning()
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        linuxEnvironment = LinuxEnvironmentController(applicationContext)
        GitHubTokenStore.initialize(applicationContext)
        val providerStorage = ProviderVaultStorage(applicationContext)
        val providerVault = ProviderKeyVault(providerStorage, providerStorage)
        val projectWorkspace = ProjectWorkspace(filesDir)
        val commandRunner = LinuxCommandRunner(linuxEnvironment, providerVault)
        val activeDesktopDirectory = AtomicReference(File(filesDir, "workspace"))
        val phoneSettings = WorkspaceStateStore(filesDir).load().phoneTools
        enabledPhoneTools.set(phoneToolNames(phoneSettings.enabled, phoneSettings.alerts, phoneSettings.workspaceFiles, phoneSettings.deviceInfo, phoneSettings.clipboard, phoneSettings.desktopControl, phoneSettings.filter))
        val mcpServer = LoopbackMcpHttpServer(McpWorkspaceTools.create(
            filesDirectory = filesDir,
            enabledTools = { enabledPhoneTools.get() },
            diagnostic = { event, details -> diagnosticLogManager.log("mcp", event, details) },
            phoneTools = phoneToolCallbacks(applicationContext) { action ->
                val command = when {
                    action == "status" -> "bash /workspace/.kubedroid/bin/kubedroid-gui status"
                    action == "stop" -> "bash /workspace/.kubedroid/bin/kubedroid-gui stop"
                    action in setOf("terminal", "browser", "files") -> "bash /workspace/.kubedroid/bin/kubedroid-gui app $action"
                    else -> null
                }
                if (command == null) false to "Unsupported desktop action"
                else commandRunner.run(command, activeDesktopDirectory.get(), timeoutSeconds = 10).let { it.success to it.output }
            },
        ), diagnostics = diagnosticLogManager)
        val mcpEndpoint = mcpServer.start()
        mcpHttpServer = mcpServer
        val gitExecutor = LinuxGitCommandExecutor(commandRunner)
        val workspaceGit = WorkspaceGit(commandExecutor = gitExecutor)
        terminalSessions = TerminalSessionManager(
            context = applicationContext,
            clipboardCopy = { text -> clipboard.setPrimaryClip(ClipData.newPlainText("Terminal", text)) },
            launchSpecProvider = { linuxEnvironment.launchSpec(providerVault.environment()) },
            initialColorScheme = { TerminalColorSchemes.forTheme(WorkspaceStateStore(filesDir).load().darkTheme) },
        )
        val viewModel = WorkspaceShellViewModel(
            store = WorkspaceStateStore(filesDir),
            runtimeController = runtimeClient,
            terminalSessions = terminalSessions,
            linuxEnvironment = linuxEnvironment,
        )
        setContent {
            val state by viewModel.state.collectAsState()
            WorkspaceTheme(darkTheme = state.darkTheme) {
                WorkspaceShell(
                    viewModel = viewModel,
                    terminalSessions = terminalSessions,
                    projectWorkspace = projectWorkspace,
                    workspaceGit = workspaceGit,
                    gitExecutor = gitExecutor,
                    commandRunner = commandRunner,
                    providerVault = providerVault,
                    linuxEnvironment = linuxEnvironment,
                    mcpEndpoint = mcpEndpoint,
                    diagnosticLogManager = diagnosticLogManager,
                    enabledPhoneTools = enabledPhoneTools,
                    onActiveProjectChanged = { name ->
                        val directory = name?.let { projectWorkspace.project(it)?.directory }
                        activeDesktopDirectory.set(directory ?: File(filesDir, "workspace"))
                        linuxEnvironment.setActiveProjectDirectory(directory)
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        if (::terminalSessions.isInitialized) terminalSessions.close()
        mcpHttpServer?.close()
        mcpHttpServer = null
        if (::linuxEnvironment.isInitialized) linuxEnvironment.close()
        if (::diagnosticLogManager.isInitialized) diagnosticLogManager.close()
        if (::runtimeClient.isInitialized) runtimeClient.close()
        super.onDestroy()
    }
}

@OptIn(ExperimentalHazeApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun WorkspaceShell(
    viewModel: WorkspaceShellViewModel,
    terminalSessions: TerminalSessionManager,
    projectWorkspace: ProjectWorkspace,
    workspaceGit: WorkspaceGit,
    gitExecutor: GitCommandExecutor,
    commandRunner: LinuxCommandRunner,
    providerVault: ProviderKeyVault,
    linuxEnvironment: LinuxEnvironmentController,
    mcpEndpoint: LoopbackMcpHttpServer.Endpoint,
    diagnosticLogManager: DiagnosticLogManager,
    enabledPhoneTools: AtomicReference<Set<String>>,
    onActiveProjectChanged: (String?) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val linuxState by viewModel.linuxState.collectAsState()
    val runtime by viewModel.runtimeSnapshot.collectAsState()
    val colors = WorkspaceThemeColors
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var headerBottomPx by remember { mutableStateOf(0) }
    var screenFullscreen by remember { mutableStateOf(false) }
    var toolsSetupRunning by remember { mutableStateOf(false) }
    var desktopInstallRunning by remember { mutableStateOf(false) }
    var resumeCount by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumeCount++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val preferences = remember(context) { context.getSharedPreferences(PREFERENCES_FILE, 0) }
    var startDesktopOnLaunch by remember { mutableStateOf(preferences.getBoolean(START_DESKTOP_ON_LAUNCH, true)) }
    var diagnosticLogsEnabled by remember { mutableStateOf(preferences.getBoolean(DIAGNOSTIC_LOGGING_ENABLED, false)) }
    LaunchedEffect(diagnosticLogManager) { diagnosticLogManager.log("app", "session_started", "version=${BuildConfig.VERSION_NAME}") }
    var crashReport by remember(context) { mutableStateOf(CrashRecoveryRecorder.read(context.filesDir)) }
    LaunchedEffect(diagnosticLogManager, crashReport != null) {
        if (crashReport != null) diagnosticLogManager.log("crash", "previous_crash_report", "redacted_report_available=true")
    }
    var crashReportMessage by remember { mutableStateOf<String?>(null) }
    var desktopAutoStartError by remember { mutableStateOf<String?>(null) }
    val desktopContextPermissions by rememberUpdatedState(state.phoneTools.desktopControl to (linuxState.activeDistro != null && !linuxState.useBasicShell))
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val hazeState = rememberHazeState()
    val blurStyle = remember(colors.surface) {
        HazeDefaults.style(
            backgroundColor = colors.surface,
            tint = HazeDefaults.tint(colors.surface.copy(alpha = 0.55f)),
            blurRadius = 18.dp,
        )
    }
    val scope = rememberCoroutineScope()
    val agentManager = remember(scope, commandRunner, state.activeProjectName, linuxState.activeDistro, linuxState.useBasicShell) {
        AgentManager(scope, AgentInstallProbe {
            if (linuxState.useBasicShell || linuxState.activeDistro == null) {
                AgentBatchCheckResult(false, "Linux is not ready")
            } else withContext(kotlinx.coroutines.Dispatchers.IO) {
                val directory = state.activeProjectName?.let(projectWorkspace::project)?.directory
                    ?: java.io.File(context.filesDir, "workspace")
                val check = "for agent in opencode claude codex gemini; do if command -v \"${'$'}agent\" >/dev/null 2>&1; then printf '%s=1\\n' \"${'$'}agent\"; else printf '%s=0\\n' \"${'$'}agent\"; fi; done"
                val result = commandRunner.run(check, directory, timeoutSeconds = 8)
                AgentBatchCheckResult(result.success, result.output)
            }
        })
    }
    val agentStatuses by agentManager.statuses.collectAsState()
    val activeChatDirectory = remember(state.activeProjectName, projectWorkspace) {
        state.activeProjectName?.let(projectWorkspace::project)?.directory ?: java.io.File(context.filesDir, "workspace")
    }
    val guiController = remember(commandRunner, activeChatDirectory) {
        GuiDesktopController(
            runCommand = { command, environment ->
                val result = runInterruptible(kotlinx.coroutines.Dispatchers.IO) {
                    commandRunner.run(command, activeChatDirectory, environment)
                }
                result.success to result.output
            },
            runCommandStreaming = { command, environment, onOutput ->
                val result = commandRunner.runStreaming(command, activeChatDirectory, environment, onOutput = onOutput)
                result.success to result.output
            },
            workspaceDirectory = activeChatDirectory,
            diagnostic = { event, details -> diagnosticLogManager.log("gui", event, details) },
        )
    }
    DisposableEffect(guiController) { onDispose { guiController.close() } }
    LaunchedEffect(guiController, startDesktopOnLaunch, linuxState.activeDistro, linuxState.useBasicShell, state.mode) {
        if (WorkspaceInteractionPolicy.shouldAutoStartDesktop(
                preferenceEnabled = startDesktopOnLaunch,
                mode = state.mode,
                linuxReady = linuxState.activeDistro != null && !linuxState.useBasicShell,
            )) {
            try {
                desktopAutoStartError = guiController.startOnDesktopEntry(768, 1024)?.exceptionOrNull()?.message
                guiController.currentClient()?.setVisible(state.mode == WorkspaceMode.Screen)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                desktopAutoStartError = failure.message ?: "Desktop could not start. Check details or retry."
            }
        } else desktopAutoStartError = null
    }
    LaunchedEffect(guiController, state.mode) { guiController.currentClient()?.setVisible(state.mode == WorkspaceMode.Screen) }
    val chatController = remember(scope, linuxEnvironment, projectWorkspace, commandRunner, providerVault, activeChatDirectory, state.activeSessionId, state.mcpServers, mcpEndpoint) {
        ChatAcpController(
            scope = scope,
            linux = linuxEnvironment,
            commandRunner = commandRunner,
            vault = providerVault,
            activeDirectory = { activeChatDirectory },
            initialMessages = state.messages,
            mcpServers = {
                listOf(McpServerConfig(
                    name = "kubedroid-workspace",
                    command = "/usr/bin/python3",
                    args = listOf("/workspace/.kubedroid/bin/kubedroid-mcp-stdio"),
                    env = mapOf(
                        "KUBEDROID_MCP_URL" to "http://127.0.0.1:${mcpEndpoint.port}/mcp",
                        "KUBEDROID_MCP_TOKEN" to mcpEndpoint.bearerToken,
                    ),
                )) + state.mcpServers
            },
            liveDesktopContext = {
                if (!desktopContextPermissions.first) "Desktop MCP controls are off; do not claim live desktop access."
                else if (!desktopContextPermissions.second) "Linux is not active; the desktop is unavailable."
                else {
                    val result = withContext(kotlinx.coroutines.Dispatchers.IO) {
                        commandRunner.run("bash /workspace/.kubedroid/bin/kubedroid-gui status", activeChatDirectory, timeoutSeconds = 8)
                    }
                    when {
                        !result.success -> "Live desktop status could not be verified. Do not claim that it is running."
                        else -> {
                            val installed = result.output.lineSequence().any { it.trim() == "INSTALLED" }
                            val port = Regex("RUNNING (\\d+)").find(result.output)?.groupValues?.getOrNull(1)?.toIntOrNull()
                            val stopped = result.output.lineSequence().any { it.trim() == "STOPPED" }
                            val known = when {
                                port != null -> dev.nazatric.kubedroid.gui.GuiDesktopStatus(installed, true, port)
                                installed && stopped -> dev.nazatric.kubedroid.gui.GuiDesktopStatus(installed = true, running = false)
                                result.output.lineSequence().any { it.trim() == "NOT_INSTALLED" } -> dev.nazatric.kubedroid.gui.GuiDesktopStatus(installed = false)
                                else -> null
                            }
                            if (known == null) "Desktop status could not be verified. Do not claim Linux apps are open."
                            else guiController.agentContext(known)
                        }
                    }
                }
            },
            diagnostic = { event, details -> diagnosticLogManager.log("acp", event, details) },
        )
    }
    val chatState by chatController.state.collectAsState()
    LaunchedEffect(chatState.connection) {
        val label = when (chatState.connection) {
            AcpConnectionState.DISCONNECTED -> "disconnected"
            AcpConnectionState.CONNECTING -> "connecting"
            AcpConnectionState.READY -> "ready"
            AcpConnectionState.BUSY -> "busy"
            AcpConnectionState.RECONNECTING -> "reconnecting"
            is AcpConnectionState.ERROR -> "error"
        }
        diagnosticLogManager.log("agent", "connection_state", "state=$label")
    }
    val parallelSessions by chatController.parallelSessions.collectAsState()
    val parallelSessionIds = parallelSessions.map { it.id }
    var parallelMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(chatState.messages, state.activeSessionId) {
        viewModel.updateChatMessages(chatState.messages.map { line ->
            WorkspaceMessage(
                id = line.id, text = line.text, isAssistant = line.assistant, agentName = line.agentName,
                modelName = line.modelName, thoughtText = line.thoughtText, toolCalls = line.toolCalls,
                planSteps = line.planSteps, isStreaming = line.isStreaming, stopReason = line.stopReason,
            )
        })
    }
    DisposableEffect(chatController) { onDispose { chatController.close() } }
    var resetLinuxConfirmation by remember { mutableStateOf(false) }
    var pendingShellSwitch by remember { mutableStateOf<String?>(null) }
    var pendingProjectSwitch by remember { mutableStateOf<String?>(null) }
    var pendingProjectInstructions by remember { mutableStateOf<Pair<java.io.File, String>?>(null) }
    var pendingExportProject by remember { mutableStateOf<java.io.File?>(null) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    val exportDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val project = pendingExportProject
        pendingExportProject = null
        if (uri != null && project != null) {
            runCatching {
                val archive = java.io.File(context.cacheDir, "${project.name}.zip")
                exportProjectAsZip(project, archive)
                context.contentResolver.openOutputStream(uri)?.use { output -> archive.inputStream().use { it.copyTo(output) } }
                    ?: error("Could not write download")
                archive.delete()
            }.onFailure { exportMessage = it.message ?: "Export failed" }
        }
    }
    var notificationsOff by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED,
        )
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        context.getSharedPreferences(PREFERENCES_FILE, 0).edit().putBoolean(NOTIFICATIONS_ASKED, true).apply()
        notificationsOff = !granted
        viewModel.startRuntime()
    }
    val phoneAlertPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showPhoneToolsTestNotification(context)
    }

    LaunchedEffect(state.phoneTools) {
        val settings = state.phoneTools
        enabledPhoneTools.set(phoneToolNames(settings.enabled, settings.alerts, settings.workspaceFiles, settings.deviceInfo, settings.clipboard, settings.desktopControl, settings.filter))
    }
    LaunchedEffect(agentManager) { agentManager.refresh() }
    LaunchedEffect(linuxState.activeDistro, linuxState.useBasicShell) { viewModel.setHasDevTools(null) }
    LaunchedEffect(linuxState.activeDistro, linuxState.useBasicShell, activeChatDirectory, toolsSetupRunning, resumeCount) {
        if (state.hasDevTools == true && !toolsSetupRunning) return@LaunchedEffect
        if (linuxState.activeDistro == null || linuxState.useBasicShell) {
            viewModel.setHasDevTools(null)
            toolsSetupRunning = false
            return@LaunchedEffect
        }
        viewModel.setHasDevTools(null)
        val attempts = if (toolsSetupRunning) 90 else 5
        val observations = mutableListOf<Boolean>()
        repeat(attempts) {
            val available = withContext(kotlinx.coroutines.Dispatchers.IO) {
                commandRunner.run(
                    "command -v git >/dev/null 2>&1 && command -v curl >/dev/null 2>&1 && command -v python3 >/dev/null 2>&1 && command -v node >/dev/null 2>&1 && command -v npm >/dev/null 2>&1 && node -p 'parseInt(process.versions.node, 10) >= 20 ? 0 : 1' 2>/dev/null | grep -qx 0 && npm --version >/dev/null 2>&1",
                    activeChatDirectory,
                    timeoutSeconds = 5,
                ).success
            }
            observations += available
            val result = DeveloperToolsProbePolicy.result(observations, attempts)
            if (result == true) {
                diagnosticLogManager.log("terminal", "developer_tools_probe", "available=true")
                viewModel.setHasDevTools(true)
                toolsSetupRunning = false
                return@LaunchedEffect
            }
            if (it < attempts - 1) kotlinx.coroutines.delay(1_000)
        }
        val result = DeveloperToolsProbePolicy.result(observations, attempts)
        diagnosticLogManager.log("terminal", "developer_tools_probe", "available=${result == true}")
        viewModel.setHasDevTools(result)
        toolsSetupRunning = false
    }
    var previousMode by remember { mutableStateOf(state.mode) }
    LaunchedEffect(chatController, state.mode, linuxState.activeDistro, linuxState.useBasicShell, state.activeProjectName, chatState.agentId, agentStatuses[chatState.agentId]) {
        if (ChatAgentUiPolicy.shouldAutoConnect(state.mode, linuxState.activeDistro != null && !linuxState.useBasicShell, agentStatuses) && agentStatuses[chatState.agentId] == AgentInstallStatus.INSTALLED) {
            chatController.connect()
        }
    }
    LaunchedEffect(state.mode) {
        diagnosticLogManager.log("terminal", "workspace_mode_changed", "mode=${state.mode}")
        if (state.mode != WorkspaceMode.Screen) screenFullscreen = false
        if (previousMode == WorkspaceMode.Terminal && state.mode != WorkspaceMode.Terminal) agentManager.refresh()
        previousMode = state.mode
    }
    LaunchedEffect(state.mode, drawerState.isOpen, state.destination) {
        if (WorkspaceInteractionPolicy.shouldDismissKeyboard(state.mode, drawerState.isOpen, state.destination)) {
            keyboardController?.hide()
            focusManager.clearFocus()
        }
    }
    LaunchedEffect(state.activeProjectName, linuxState.activeDistro, linuxState.useBasicShell) {
        onActiveProjectChanged(state.activeProjectName)
    }
    LaunchedEffect(linuxState.activeDistro, linuxState.useBasicShell) {
        viewModel.restartTerminalForShellChange()
    }

    fun openDrawer() {
        keyboardController?.hide()
        focusManager.clearFocus()
        scope.launch { drawerState.open() }
    }

    fun startRuntimeWithPermission() {
        if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            notificationsOff = false
            viewModel.startRuntime()
            return
        }
        val prefs = context.getSharedPreferences(PREFERENCES_FILE, 0)
        if (!prefs.getBoolean(NOTIFICATIONS_ASKED, false)) {
            prefs.edit().putBoolean(NOTIFICATIONS_ASKED, true).apply()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            notificationsOff = true
            viewModel.startRuntime()
        }
    }

    val openParallelSession: () -> Unit = {
        parallelMessage = null
        if (parallelSessionIds.size >= 2) {
            parallelMessage = "Close a session first"
        } else {
            scope.launch {
                val id = "parallel-${System.currentTimeMillis()}"
                val directory = File(activeChatDirectory, ".kubedroid/worktrees")
                val manager = GitWorktreeManager(gitExecutor, directory)
                val result = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    manager.add(activeChatDirectory, id, "kubedroid/$id", GitHubTokenStore().read())
                }
                val worktree = File(directory, id)
                if (result.success && chatController.openParallelSession(id, chatState.agentId, worktree)) {
                    parallelMessage = null
                } else {
                    if (result.success) withContext(kotlinx.coroutines.Dispatchers.IO) { manager.remove(activeChatDirectory, id, force = true) }
                    parallelMessage = if (result.success) "Could not start another session" else result.message.ifBlank { "Could not open a session" }
                }
            }
        }
    }

    // unslop-anything-ignore drawer-nav: primary destinations are always visible in this header.
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.fillMaxWidth(.86f),
                drawerContainerColor = colors.surfaceLow,
                drawerContentColor = colors.textPrimary,
            ) {
                WorkspaceDrawer(
                    sessions = state.sessions,
                    activeId = state.activeSessionId,
                    darkTheme = state.darkTheme,
                    keepAwake = state.keepAwake,
                    runtime = runtime,
                    notificationsOff = notificationsOff,
                    linuxState = linuxState,
                    toolsExpanded = state.toolsExpanded,
                    activeProjectName = state.activeProjectName,
                    installedAgentCount = agentStatuses.values.count { it == AgentInstallStatus.INSTALLED },
                    onToggleTools = viewModel::toggleToolsBranch,
                    onLinuxSettings = { viewModel.openLinux(); scope.launch { drawerState.close() } },
                    onProjects = { viewModel.openProjects(); scope.launch { drawerState.close() } },
                    onAiTools = { viewModel.openAiTools(); scope.launch { drawerState.close() } },
                    onGitHub = { viewModel.openGitHub(); scope.launch { drawerState.close() } },
                    onSettings = { viewModel.openSettings(); scope.launch { drawerState.close() } },
                    onThemeToggle = viewModel::toggleTheme,
                    onKeepAwakeChange = viewModel::setKeepAwake,
                    onStart = {
                        diagnosticLogManager.log("runtime", "start_requested")
                        startRuntimeWithPermission()
                    },
                    onStop = {
                        diagnosticLogManager.log("runtime", "stop_requested")
                        viewModel.stopRuntime()
                    },
                    onNewSession = {
                        viewModel.createSession()
                        scope.launch { drawerState.close() }
                    },
                    onSessionSelected = {
                        viewModel.switchSession(it)
                        scope.launch { drawerState.close() }
                    },
                    onSessionDeleted = {
                        if (viewModel.deleteSession(it)) scope.launch { drawerState.close() }
                    },
                )
            }
        },
        scrimColor = Color.Black.copy(alpha = 0.52f),
    ) {
        Box(Modifier.fillMaxSize().background(colors.canvas)) {
            WorkspaceContent(
                state = state,
                linuxState = linuxState,
                viewModel = viewModel,
                guiController = guiController,
                workspaceDirectory = activeChatDirectory,
                onFullscreenChanged = { screenFullscreen = it },
                terminalSessions = terminalSessions,
                onInstallTools = {
                    toolsSetupRunning = true
                    val sessionId = state.activeSessionId ?: state.sessions.firstOrNull()?.id ?: "session-1"
                    terminalSessions.sendToSession(sessionId, "kubedroid-setup-tools")
                },
                toolsSetupRunning = toolsSetupRunning,
                desktopInstallRunning = desktopInstallRunning,
                onInstallDesktop = { onOutput ->
                    desktopInstallRunning = true
                    diagnosticLogManager.log("gui", "desktop_install_started")
                    try {
                        val result = guiController.install(onOutput)
                        if (result.first) diagnosticLogManager.log("gui", "desktop_install_finished", "success=true")
                        else diagnosticLogManager.critical("gui", "desktop_install_failed", "retryable=true")
                        result
                    } finally {
                        desktopInstallRunning = false
                    }
                },
                chatState = chatState,
                agentStatuses = agentStatuses,
                parallelSessionIds = parallelSessionIds,
                parallelSessions = parallelSessions,
                parallelMessage = parallelMessage,
                onOpenParallelSession = openParallelSession,
                onSendParallelPrompt = chatController::sendParallelPrompt,
                onCloseParallelSession = chatController::closeParallelSession,
                onChatConnect = chatController::connect,
                onChatAgentSelect = chatController::select,
                onChatModelSelect = chatController::setModel,
                onChatPermission = chatController::answerPermission,
                onChatCancel = chatController::cancel,
                onOpenAiTools = viewModel::openAiTools,
                onOpenTerminal = { viewModel.switchMode(WorkspaceMode.Terminal) },
                onRequestLinuxSwitch = {
                    if (WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(linuxState, targetBasicShell = false)) pendingShellSwitch = "linux"
                },
                onRequestBasicShell = {
                    if (WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(linuxState, targetBasicShell = true)) pendingShellSwitch = "basic"
                },
                hazeState = hazeState,
                blurStyle = blurStyle,
                onHyperlinkClick = { url -> BrowserHelper.openHttps(context, url) },
                modifier = Modifier.fillMaxSize()
                    .padding(
                        top = if (screenFullscreen) 0.dp else with(androidx.compose.ui.platform.LocalDensity.current) { headerBottomPx.coerceAtLeast(0).toDp() + 10.dp },
                        bottom = if (screenFullscreen) 0.dp else if (state.mode == WorkspaceMode.Chat) 108.dp else 24.dp,
                    ),
            )
            if (!screenFullscreen) FloatingWorkspaceHeader(
                mode = state.mode,
                onMenu = ::openDrawer,
                onMode = viewModel::switchMode,
                modifier = Modifier.align(Alignment.TopCenter).onGloballyPositioned { coordinates ->
                    headerBottomPx = (coordinates.positionInRoot().y + coordinates.size.height).toInt()
                },
            )
            if (ChatAgentUiPolicy.shouldAutoConnect(state.mode, linuxState.activeDistro != null && !linuxState.useBasicShell, agentStatuses) && agentStatuses[chatState.agentId] == AgentInstallStatus.INSTALLED) {
                FloatingCommandDock(
                    onSubmit = { text ->
                        if (viewModel.executeLocalSlashCommand(text)) {
                            if (text.trim().startsWith("/clear")) chatController.clear()
                        } else chatController.submit(text)
                    },
                    commands = chatState.commands,
                    onSlashCommand = { name ->
                        val local = "/$name"
                        if (viewModel.executeLocalSlashCommand(local) && name == "clear") chatController.clear()
                    },
                    busy = chatState.connection == AcpConnectionState.BUSY,
                    onStop = chatController::cancel,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
    if (state.destination == WorkspaceDestination.PROJECTS) {
        ProjectWorkspaceSheet(
            workspace = projectWorkspace,
            git = workspaceGit,
            gitExecutor = gitExecutor,
            commandRunner = commandRunner,
            activeProject = state.activeProjectName,
            onProjectSelected = { name ->
                if (state.activeProjectName != name) pendingProjectSwitch = name
            },
            onInjectInstructions = { projectDirectory, instructions ->
                if (state.activeProjectName == projectDirectory.name) {
                    chatController.setProjectInstructions(projectDirectory, instructions)
                    viewModel.dismissDestination()
                    viewModel.switchMode(WorkspaceMode.Chat)
                } else {
                    pendingProjectInstructions = projectDirectory to instructions
                    pendingProjectSwitch = projectDirectory.name
                }
            },
            onExport = { project -> pendingExportProject = project; exportDocument.launch("${project.name}.zip") },
            onDismiss = viewModel::dismissDestination,
        )
    }
    if (state.destination == WorkspaceDestination.AI_TOOLS) {
        AiToolsSheet(
            vault = providerVault,
            agentManager = agentManager,
            linuxReady = linuxState.activeDistro != null && !linuxState.useBasicShell,
            onOpenTerminal = { viewModel.dismissDestination(); viewModel.switchMode(WorkspaceMode.Terminal) },
            onRunCommand = { command ->
                val scriptsReady = linuxState.activeDistro?.let { LinuxRuntimeScriptsSynchronizer.syncWorkspace(activeChatDirectory, it) } == true
                if (scriptsReady) {
                    val sessionId = state.activeSessionId ?: state.sessions.firstOrNull()?.id ?: "session-1"
                    terminalSessions.sendToSession(sessionId, command)
                    toolsSetupRunning = true
                    viewModel.switchMode(WorkspaceMode.Terminal)
                    viewModel.dismissDestination()
                }
            },
            mcpServers = state.mcpServers,
            onMcpServersChanged = viewModel::setMcpServers,
            phoneTools = state.phoneTools,
            onPhoneToolsChanged = viewModel::updatePhoneTools,
            onTestAlert = {
                viewModel.testPhoneAlert()
                if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    phoneAlertPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else showPhoneToolsTestNotification(context)
            },
            onDismiss = viewModel::dismissDestination,
        )
    }
    if (state.destination == WorkspaceDestination.GITHUB) GitHubSignInDialog(onDismiss = viewModel::dismissDestination)
    if (state.destination == WorkspaceDestination.SETTINGS) DiagnosticSettingsSheet(
        enabled = diagnosticLogsEnabled,
        onEnabledChange = { enabled ->
            diagnosticLogsEnabled = enabled
            preferences.edit().putBoolean(DIAGNOSTIC_LOGGING_ENABLED, enabled).apply()
            diagnosticLogManager.setEnabled(enabled)
            if (enabled) diagnosticLogManager.log("settings", "diagnostic_logging_enabled")
        },
        onExport = { diagnosticLogManager.flushNow() },
        onDismiss = viewModel::dismissDestination,
    )
    exportMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { exportMessage = null },
            containerColor = colors.surface,
            title = { Text("Export failed") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { exportMessage = null }) { Text("OK") } },
        )
    }
    if (state.destination == WorkspaceDestination.LINUX) {
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissDestination,
            containerColor = colors.surface,
            tonalElevation = 0.dp,
            shape = WorkspaceShapes.sheet,
        ) {
            LinuxSettingsSheet(
                state = linuxState,
                onSelect = viewModel::selectLinuxDistro,
                onInstall = {
                    if (linuxState.installedDistro == linuxState.selectedDistro) {
                        if (WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(linuxState, targetBasicShell = false)) {
                            pendingShellSwitch = "linux"
                        }
                        viewModel.dismissDestination()
                    } else viewModel.startLinuxInstall()
                },
                onCancel = viewModel::cancelLinuxInstall,
                onBasicShell = {
                    if (WorkspaceInteractionPolicy.shouldPromptForRuntimeSwitch(linuxState, targetBasicShell = true)) {
                        pendingShellSwitch = "basic"
                    }
                    viewModel.dismissDestination()
                },
                onReset = { viewModel.dismissDestination(); resetLinuxConfirmation = true },
                startDesktopOnLaunch = startDesktopOnLaunch,
                onStartDesktopOnLaunchChange = { enabled ->
                    startDesktopOnLaunch = enabled
                    preferences.edit().putBoolean(START_DESKTOP_ON_LAUNCH, enabled).apply()
                },
            )
        }
    }
    pendingProjectSwitch?.let { projectName ->
        AlertDialog(
            onDismissRequest = {
                pendingProjectSwitch = null
                pendingProjectInstructions = null
            },
            containerColor = colors.surface,
            title = { Text("Change project?") },
            text = { Text("The terminal will restart in this project.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setActiveProject(projectName)
                    pendingProjectSwitch = null
                    val instructions = pendingProjectInstructions?.takeIf { it.first.name == projectName }
                    pendingProjectInstructions = null
                    if (instructions != null) {
                        chatController.setProjectInstructions(instructions.first, instructions.second)
                        viewModel.dismissDestination()
                        viewModel.switchMode(WorkspaceMode.Chat)
                    }
                }) { Text("Switch") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingProjectSwitch = null
                    pendingProjectInstructions = null
                }) { Text("Cancel") }
            },
        )
    }
    pendingShellSwitch?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingShellSwitch = null },
            containerColor = colors.surface,
            title = { Text("Restart terminal?") },
            text = { Text("Changing shells closes the current terminal.") },
            confirmButton = {
                TextButton(onClick = {
                    if (target == "basic") viewModel.useBasicShell() else viewModel.useInstalledLinux()
                    pendingShellSwitch = null
                }) { Text("Switch") }
            },
            dismissButton = { TextButton(onClick = { pendingShellSwitch = null }) { Text("Cancel") } },
        )
    }
    if (resetLinuxConfirmation) {
        AlertDialog(
            onDismissRequest = { resetLinuxConfirmation = false },
            containerColor = colors.surface,
            title = { Text("Reset Linux") },
            text = { Text("Your workspace files will stay safe.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.resetLinux()
                    resetLinuxConfirmation = false
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { resetLinuxConfirmation = false }) { Text("Cancel") } },
        )
    }
    desktopAutoStartError?.takeIf { crashReport == null }?.let { message ->
        AlertDialog(
            onDismissRequest = { desktopAutoStartError = null },
            containerColor = colors.surface,
            title = { Text("Desktop not ready") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = {
                    desktopAutoStartError = null
                    scope.launch {
                        val result = guiController.start(768, 1024)
                        desktopAutoStartError = result.exceptionOrNull()?.message
                        guiController.currentClient()?.setVisible(state.mode == WorkspaceMode.Screen)
                    }
                }) { Text("Retry") }
            },
            dismissButton = { TextButton(onClick = { desktopAutoStartError = null }) { Text("Dismiss") } },
        )
    }
    if (crashReport != null) {
        AlertDialog(
            onDismissRequest = {
                CrashRecoveryRecorder.clear(context.filesDir)
                crashReport = null
                crashReportMessage = null
            },
            containerColor = colors.surface,
            title = { Text("App recovered") },
            text = { Text(crashReportMessage ?: "KubeDroid closed unexpectedly last time. The report is stored only on this device.") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val report = crashReport.orEmpty()
                        val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                        manager.setPrimaryClip(ClipData.newPlainText("KubeDroid crash report", report))
                        crashReportMessage = "Crash report copied."
                    }) { Text("Copy") }
                    TextButton(onClick = {
                        crashReportMessage = if (diagnosticLogManager.exportText("kubedroid-crash-report.txt", crashReport.orEmpty()) != null) {
                            "Crash report exported to Download/Logs."
                        } else "Could not export the crash report."
                    }) { Text("Export") }
                    TextButton(onClick = {
                        CrashRecoveryRecorder.clear(context.filesDir)
                        crashReport = null
                        crashReportMessage = null
                        viewModel.switchMode(WorkspaceMode.Chat)
                    }) { Text("Open Chat") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    CrashRecoveryRecorder.clear(context.filesDir)
                    crashReport = null
                    crashReportMessage = null
                }) { Text("Dismiss") }
            },
        )
    }
}

@Composable
private fun FloatingWorkspaceHeader(
    mode: WorkspaceMode,
    onMenu: () -> Unit,
    onMode: (WorkspaceMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    Row(
        modifier.fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(WorkspaceShapes.composer)
            .background(colors.surface)
            .border(1.dp, colors.borderSubtle, WorkspaceShapes.composer)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier.size(48.dp).tactileClickable(onClick = onMenu).semantics { contentDescription = "Open menu" },
            shape = WorkspaceShapes.composer,
            color = colors.surfaceRaised,
        ) {
            Box(contentAlignment = Alignment.Center) { WorkspaceIconView(WorkspaceIcons.SidebarSimple, contentDescription = "Open menu") }
        }
        WorkspaceModePill(
            selected = mode.label,
            onSelect = { label -> onMode(WorkspaceMode.entries.first { it.label == label }) },
            modifier = Modifier.weight(1f),
        )
    }
}

private val WorkspaceMode.label: String
    get() = when (this) {
        WorkspaceMode.Chat -> "Chat"
        WorkspaceMode.Terminal -> "Terminal"
        WorkspaceMode.Screen -> "Screen"
    }

@OptIn(ExperimentalAnimationApi::class, ExperimentalHazeApi::class)
@Composable
private fun WorkspaceContent(
    state: WorkspaceShellState,
    linuxState: LinuxEnvironmentState,
    viewModel: WorkspaceShellViewModel,
    terminalSessions: TerminalSessionManager,
    onInstallTools: () -> Unit,
    toolsSetupRunning: Boolean,
    desktopInstallRunning: Boolean,
    onInstallDesktop: suspend ((String) -> Unit) -> Pair<Boolean, String>,
    guiController: GuiDesktopController,
    workspaceDirectory: File,
    onFullscreenChanged: (Boolean) -> Unit,
    chatState: ChatAgentState,
    agentStatuses: Map<AgentId, AgentInstallStatus>,
    parallelSessionIds: List<String>,
    parallelSessions: List<ParallelChatSessionState>,
    parallelMessage: String?,
    onOpenParallelSession: () -> Unit,
    onSendParallelPrompt: (String, String) -> Unit,
    onCloseParallelSession: (String) -> Boolean,
    onChatConnect: () -> Unit,
    onChatAgentSelect: (AgentId) -> Unit,
    onChatModelSelect: (String) -> Unit,
    onChatPermission: (String?) -> Unit,
    onChatCancel: () -> Unit,
    onOpenAiTools: () -> Unit,
    onOpenTerminal: () -> Unit,
    onRequestLinuxSwitch: () -> Unit,
    onRequestBasicShell: () -> Unit,
    hazeState: HazeState,
    blurStyle: HazeStyle,
    onHyperlinkClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    val context = LocalContext.current
    if (state.mode == WorkspaceMode.Terminal && state.activeSessionId != null) {
        if (!linuxState.useBasicShell && linuxState.activeDistro == null) {
            LinuxSetupView(
                state = linuxState,
                onSelect = viewModel::selectLinuxDistro,
                onInstall = {
                    if (linuxState.installedDistro == linuxState.selectedDistro) onRequestLinuxSwitch() else viewModel.startLinuxInstall()
                },
                onCancel = viewModel::cancelLinuxInstall,
                onBasicShell = onRequestBasicShell,
                modifier = modifier,
            )
        } else {
            val controller = remember(terminalSessions, state.activeSessionId) {
                terminalSessions.session(state.activeSessionId)
            }
            WorkspaceTerminal(
                controller = controller,
                darkTheme = state.darkTheme,
                hazeState = hazeState,
                blurStyle = blurStyle,
                onPasteRequest = {
                    runCatching {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clip = clipboard?.primaryClip
                        if (clip != null && clip.itemCount > 0) controller.paste(clip.getItemAt(0).coerceToText(context).toString())
                    }
                },
                onHyperlinkClick = onHyperlinkClick,
                showInstallToolsOffer = WorkspaceInteractionPolicy.shouldShowInstallToolsOffer(
                    linuxReady = linuxState.installedDistro != null && !linuxState.useBasicShell,
                    setupRunning = toolsSetupRunning || desktopInstallRunning,
                    hasDevTools = state.hasDevTools,
                    dismissed = state.installToolsOfferDismissed,
                ),
                onInstallTools = onInstallTools,
                modifier = modifier.padding(horizontal = 6.dp),
            )
        }
    } else if (state.mode == WorkspaceMode.Chat) {
        ChatPanel(
            modifier = modifier,
            chatState = chatState,
            agentStatuses = agentStatuses,
            linuxReady = linuxState.activeDistro != null && !linuxState.useBasicShell,
            onAgentSelect = onChatAgentSelect,
            onConnect = onChatConnect,
            onModelSelect = onChatModelSelect,
            onPermission = onChatPermission,
            onCancel = onChatCancel,
            onOpenAiTools = onOpenAiTools,
            onOpenTerminal = onOpenTerminal,
            parallelSessionIds = parallelSessionIds,
            parallelSessions = parallelSessions,
            parallelMessage = parallelMessage,
            onOpenParallelSession = onOpenParallelSession,
            onSendParallelPrompt = onSendParallelPrompt,
            onCloseParallelSession = onCloseParallelSession,
        )
    } else if (state.mode == WorkspaceMode.Screen) {
        ScreenPreview(
            controller = guiController,
            workspaceDirectory = workspaceDirectory,
            linuxInstalled = linuxState.activeDistro != null && !linuxState.useBasicShell,
            onGoToTerminal = { viewModel.switchMode(WorkspaceMode.Terminal) },
            onInstallDesktop = onInstallDesktop,
            onFullscreenChanged = onFullscreenChanged,
            modifier = modifier,
        )
    } else {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            AnimatedContent(targetState = state.mode, label = "workspaceMode") { mode ->
                when (mode) {
                    WorkspaceMode.Chat -> WorkspaceEmptyState(
                        icon = WorkspaceIcons.ChatsTeardrop,
                        title = "Start a session",
                        message = "Type below to test the workspace.",
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                    WorkspaceMode.Terminal -> WorkspaceEmptyState(
                        icon = WorkspaceIcons.TerminalWindow, title = "Terminal", message = "No session selected.",
                    )
                    WorkspaceMode.Screen -> WorkspaceEmptyState(
                        icon = WorkspaceIcons.Monitor, title = "Screen", message = "Nothing to show yet.",
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingCommandDock(
    onSubmit: (String) -> Unit,
    commands: List<AcpSlashCommand>,
    onSlashCommand: (String) -> Unit,
    busy: Boolean,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    var text by remember { mutableStateOf("") }
    var slashPickerOpen by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val localCommands = remember { listOf(AcpSlashCommand("new", "New session"), AcpSlashCommand("clear", "Clear chat"), AcpSlashCommand("terminal", "Open Terminal")) }
    val allCommands = remember(commands) { (localCommands + commands).distinctBy { it.name } }
    val query = text.removePrefix("/").substringBefore(' ').lowercase()
    val filtered = allCommands.filter { query.isBlank() || it.name.lowercase().startsWith(query) }
    Column(modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
        if (slashPickerOpen) Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp)
                .border(1.dp, colors.borderSubtle, WorkspaceShapes.panel),
            color = colors.surface,
            shape = WorkspaceShapes.panel,
        ) {
            LazyColumn(Modifier.heightIn(max = 240.dp)) {
                if (filtered.isEmpty()) item { Text("No matching commands", Modifier.padding(16.dp), color = colors.textMuted) }
                items(filtered, key = { it.name }) { command ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).tactileClickable {
                            if (command in localCommands) {
                                onSlashCommand(command.name)
                                text = ""
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            } else text = "/${command.name} "
                            slashPickerOpen = false
                        }.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("/${command.name}", color = colors.textPrimary, style = MaterialTheme.typography.labelLarge)
                        Text(command.description.orEmpty(), Modifier.weight(1f), color = colors.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(WorkspaceShapes.composer)
                .background(colors.surface)
                .border(1.dp, colors.borderSubtle, WorkspaceShapes.composer)
                .padding(start = 6.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                Modifier.size(48.dp).tactileClickable {
                    slashPickerOpen = !slashPickerOpen
                    if (slashPickerOpen) text = text.takeIf { it.startsWith("/") } ?: "/"
                }.semantics { contentDescription = "Open slash commands" },
                color = colors.surfaceRaised,
                shape = WorkspaceShapes.pill,
            ) { Box(contentAlignment = Alignment.Center) { Text("/", color = colors.textPrimary, style = MaterialTheme.typography.titleLarge) } }
            TextField(
                value = text,
                onValueChange = { value -> text = value; slashPickerOpen = value.startsWith("/") },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask or type anything...", color = colors.textMuted) },
                textStyle = MaterialTheme.typography.bodyLarge,
                singleLine = false,
                maxLines = 4,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = colors.accent,
                ),
            )
            Surface(
                modifier = Modifier.size(48.dp).tactileClickable {
                    if (busy) onStop() else if (text.isNotBlank()) {
                        onSubmit(text)
                        text = ""
                        slashPickerOpen = false
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
                }.semantics { contentDescription = if (busy) "Stop response" else "Send" },
                color = if (busy) colors.surfaceRaised else colors.accent,
                shape = WorkspaceShapes.pill,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (busy) Text("Stop", color = colors.textPrimary, style = MaterialTheme.typography.labelSmall)
                    else WorkspaceIconView(WorkspaceIcons.PaperPlaneRight, contentDescription = "Send")
                }
            }
        }
    }
}

@Composable
private fun WorkspaceDrawer(
    sessions: List<WorkspaceSession>,
    activeId: String?,
    darkTheme: Boolean,
    keepAwake: Boolean,
    runtime: RuntimeSnapshot,
    notificationsOff: Boolean,
    linuxState: LinuxEnvironmentState,
    toolsExpanded: Boolean,
    activeProjectName: String?,
    installedAgentCount: Int,
    onToggleTools: () -> Unit,
    onLinuxSettings: () -> Unit,
    onProjects: () -> Unit,
    onAiTools: () -> Unit,
    onGitHub: () -> Unit,
    onSettings: () -> Unit,
    onThemeToggle: () -> Unit,
    onKeepAwakeChange: (Boolean) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onNewSession: () -> Unit,
    onSessionSelected: (String) -> Unit,
    onSessionDeleted: (String) -> Unit,
) {
    val colors = WorkspaceThemeColors
    Column(
        Modifier.fillMaxSize().background(colors.surfaceLow).statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("KubeDroid", Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
            Surface(
                modifier = Modifier.size(48.dp).tactileClickable(onClick = onThemeToggle).semantics { contentDescription = if (darkTheme) "Switch to light theme" else "Switch to dark theme" },
                color = colors.surfaceRaised,
                shape = WorkspaceShapes.composer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    WorkspaceIconView(if (darkTheme) WorkspaceIcons.Sun else WorkspaceIcons.Moon, contentDescription = if (darkTheme) "Switch to light theme" else "Switch to dark theme")
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().tactileClickable(onClick = onNewSession),
            color = colors.accent,
            shape = WorkspaceShapes.composer,
        ) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 17.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                WorkspaceIconView(WorkspaceIcons.Plus, contentDescription = null)
                Text("New Session", color = colors.onAccent, style = MaterialTheme.typography.titleMedium)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item { Spacer(Modifier.size(24.dp)) }
            items(sessions, key = { it.id }) { session ->
                val active = session.id == activeId
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .tactileClickable(onClick = { onSessionSelected(session.id) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (active) Box(Modifier.size(width = 3.dp, height = 24.dp).clip(CircleShape).background(colors.accent)) else Spacer(Modifier.size(width = 3.dp, height = 24.dp))
                    Spacer(Modifier.size(14.dp))
                    Text(session.title, Modifier.weight(1f), color = if (active) colors.textPrimary else colors.textSecondary, style = MaterialTheme.typography.bodyLarge)
                    if (sessions.size > 1) {
                        Surface(
                            modifier = Modifier.size(48.dp)
                                .tactileClickable(onClick = { onSessionDeleted(session.id) })
                                .semantics { contentDescription = "Delete ${session.title}" },
                            color = Color.Transparent,
                            shape = WorkspaceShapes.pill,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                WorkspaceIconView(WorkspaceIcons.X, contentDescription = "Delete ${session.title}", size = 18.dp)
                            }
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.size(8.dp))
                val toolsRotation by androidx.compose.animation.core.animateFloatAsState(if (toolsExpanded) 180f else 0f, label = "toolsChevron")
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).tactileClickable(onClick = onToggleTools)
                        .semantics { contentDescription = if (toolsExpanded) "Collapse tools" else "Expand tools" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WorkspaceIconView(WorkspaceIcons.SquaresFour, contentDescription = null)
                    Text("Tools", Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
                    WorkspaceIconView(WorkspaceIcons.CaretDown, if (toolsExpanded) "Collapse tools" else "Expand tools", Modifier.rotate(toolsRotation), size = 18.dp)
                }
                androidx.compose.animation.AnimatedVisibility(toolsExpanded) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 8.dp)) {
                        androidx.compose.foundation.Canvas(Modifier.width(30.dp).height(252.dp)) {
                            val stroke = 1.5.dp.toPx()
                            val spine = androidx.compose.ui.graphics.Path().apply {
                                moveTo(2.dp.toPx(), 4.dp.toPx())
                                cubicTo(2.dp.toPx(), 68.dp.toPx(), 25.dp.toPx(), 180.dp.toPx(), 25.dp.toPx(), 248.dp.toPx())
                            }
                            drawPath(spine, colors.borderSubtle, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                            listOf(24, 72, 120, 168, 216).forEach { y ->
                                val branch = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(2.dp.toPx(), y.dp.toPx())
                                    cubicTo(10.dp.toPx(), y.dp.toPx(), 16.dp.toPx(), (y + 1).dp.toPx(), 28.dp.toPx(), (y + 1).dp.toPx())
                                }
                                drawPath(branch, colors.borderSubtle, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val tools = listOf(
                                Triple("Projects", WorkspaceIcons.FolderSimple, onProjects),
                                Triple("AI Tools", WorkspaceIcons.Cpu, onAiTools),
                                Triple("GitHub", WorkspaceIcons.GitBranch, onGitHub),
                                Triple("Linux", WorkspaceIcons.TerminalWindow, onLinuxSettings),
                                Triple("Settings", WorkspaceIcons.GearSix, onSettings),
                            )
                            tools.forEachIndexed { index, (label, icon, action) ->
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = true,
                                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180, delayMillis = index * 45)) +
                                        androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(180, delayMillis = index * 45)) { it / 4 },
                                ) {
                                    DrawerToolPill(label, icon, action)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.size(10.dp))
            }
        }
        WorkspaceRuntimeFooter(
            runtime = runtime,
            keepAwake = keepAwake,
            notificationsOff = notificationsOff,
            onKeepAwakeChange = onKeepAwakeChange,
            onStart = onStart,
            onStop = onStop,
        )
    }
}

@Composable
private fun DrawerToolPill(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    Surface(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).tactileClickable(onClick = onClick)
            .semantics { contentDescription = title },
        color = colors.surfaceRaised,
        shape = WorkspaceShapes.pill,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WorkspaceIconView(icon, contentDescription = null, size = 19.dp)
            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun WorkspaceRuntimeFooter(
    runtime: RuntimeSnapshot,
    keepAwake: Boolean,
    notificationsOff: Boolean,
    onKeepAwakeChange: (Boolean) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val colors = WorkspaceThemeColors
    val statusColor = when (runtime.state) {
        RuntimeLifecycleState.RUNNING -> colors.success
        RuntimeLifecycleState.STARTING -> colors.accent
        RuntimeLifecycleState.STOPPING -> colors.accent
        RuntimeLifecycleState.ERROR -> colors.textMuted
        RuntimeLifecycleState.STOPPED -> colors.textMuted
    }
    val statusLabel = when (runtime.state) {
        RuntimeLifecycleState.RUNNING -> "Running"
        RuntimeLifecycleState.STARTING, RuntimeLifecycleState.STOPPING -> "Starting"
        RuntimeLifecycleState.ERROR, RuntimeLifecycleState.STOPPED -> "Stopped"
    }
    val running = runtime.state == RuntimeLifecycleState.RUNNING || runtime.state == RuntimeLifecycleState.STARTING
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.borderSubtle))
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // unslop-anything-ignore status-dot: this single, labeled dot reflects the live service state.
            Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
            Column(Modifier.weight(1f)) {
                Text(statusLabel, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
                if (notificationsOff && Build.VERSION.SDK_INT >= 33) {
                    Text("Notifications off", color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                } else {
                    runtime.errorMessage?.let { detail ->
                        Text(detail, color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Surface(
                modifier = Modifier.height(48.dp).tactileClickable(enabled = runtime.state != RuntimeLifecycleState.STARTING && runtime.state != RuntimeLifecycleState.STOPPING) {
                    if (running) onStop() else onStart()
                }.clip(WorkspaceShapes.pill),
                color = colors.surfaceRaised,
                shape = WorkspaceShapes.pill,
            ) {
                Text(
                    when (runtime.state) {
                        RuntimeLifecycleState.RUNNING -> "Stop"
                        RuntimeLifecycleState.STARTING -> "Starting"
                        RuntimeLifecycleState.STOPPING -> "Stopping"
                        RuntimeLifecycleState.STOPPED, RuntimeLifecycleState.ERROR -> "Start"
                    },
                    Modifier.padding(horizontal = 18.dp, vertical = 13.dp),
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.borderSubtle))
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WorkspaceIconView(WorkspaceIcons.Sun, contentDescription = null, size = 20.dp)
            Text("Keep awake", Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge)
            val haptics = LocalHapticFeedback.current
            Switch(
                checked = keepAwake,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onKeepAwakeChange(it)
                },
                modifier = Modifier.semantics { contentDescription = "Keep awake" },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.onAccent,
                    checkedTrackColor = colors.accent,
                    checkedBorderColor = colors.accent,
                ),
            )
        }
    }
}

private const val PREFERENCES_FILE = "workspace_preferences"
private const val NOTIFICATIONS_ASKED = "notifications_permission_requested"
private const val START_DESKTOP_ON_LAUNCH = "start_desktop_on_launch"
private const val DIAGNOSTIC_LOGGING_ENABLED = "diagnostic_logging_enabled"
