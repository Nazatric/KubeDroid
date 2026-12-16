package ai.kubedroid.feature.workspace

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.apksandbox.SpectatorState
import ai.kubedroid.core.data.WorkspaceFolderStore
import ai.kubedroid.core.data.hostPathFromTreeUri
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.core.sandbox.TabOpenScope
import ai.kubedroid.core.sandbox.TerminalTabKind
import ai.kubedroid.feature.preview.LivePreviewSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Post-pivot workspace shell: the workspace IS the terminal — multi-tab
 * PTY sessions over the shared Shroot guest, the working Live
 * Desktop/APK Preview spectator, and Part 2 chrome: ONE 52dp top bar
 * (drawer + brand-icon tab pills + `+` sheet / folder / live-dot
 * Preview / gear) with zero second row, plus a real navigation drawer
 * (live tabs with ×, agent quick-launch, folder, Preview, Settings).
 * Every control here does something real; nothing is a placeholder.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    onOpenSettings: () -> Unit,
    onBackToSetup: () -> Unit,
) {
    val sandboxState by SandboxRuntime.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    // One controller feeds the top bar, drawer and terminal body.
    // Its open-flow runs on the PROCESS-WIDE scope: the MCP gate can
    // wait out a cold boot, and opening Settings disposes this
    // composition — a composition scope would cancel the flow mid-gate
    // and strand the tab at "Starting…" forever.
    val tabsController = remember { TabController(TabOpenScope.scope, context) }
    val store = tabsController.store
    val tabList by store.tabs.collectAsStateWithLifecycle()
    val activeId by store.activeId.collectAsStateWithLifecycle()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var pickerOpen by remember { mutableStateOf(false) }
    // Read-only Live Spectator: frames in, nothing injected.
    var spectator by remember { mutableStateOf(SpectatorState()) }

    // Workspace folder (top bar + drawer): same persisted store the
    // Settings Sandbox page uses; mounting applies on next sandbox start.
    val folderStore = remember { WorkspaceFolderStore(context) }
    var folderPath by remember { mutableStateOf(folderStore.hostPath) }
    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val path = hostPathFromTreeUri(uri.toString())
            if (path != null) {
                folderStore.hostPath = path
                SandboxRuntime.setWorkspaceBind(path)
                folderPath = path
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.workspace_folder_mounted,
                        path.substringAfterLast('/'),
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        if (sandboxState.engine == null) onBackToSetup()
    }

    if (spectator.emergency) {
        LaunchedEffect(spectator.frame) {
            kotlinx.coroutines.delay(2_500)
            spectator = spectator.acknowledgeEmergency()
        }
    }

    // Desktop/APK preview tick: green dot = a live surface (Xvfb :1
    // socket or a running virtual APK), and opening Linux auto-brings
    // the desktop up when it is down.
    val previewScope = rememberCoroutineScope()
    var aliveTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3_000)
            aliveTick = System.currentTimeMillis()
        }
    }
    val previewAlive = aliveTick.let {
        SandboxRuntime.desktopAlive() ||
            runCatching { ApkPackageManager.runningPackages().isNotEmpty() }
                .getOrDefault(false)
    }

    fun togglePreview() {
        spectator = if (spectator.surface == SpectatorState.Surface.CLOSED) {
            val pkg = runCatching { ApkPackageManager.runningPackages().firstOrNull() }
                .getOrNull()
            val now = System.currentTimeMillis()
            if (pkg != null) {
                spectator.openApk(pkg, now)
            } else {
                if (!SandboxRuntime.desktopAlive()) {
                    previewScope.launch {
                        runCatching {
                            SandboxRuntime.ensureGuestSession()
                            SandboxRuntime.ensureDesktop()
                        }
                    }
                }
                spectator.openLinux(now)
            }
        } else {
            spectator.close()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        // Device (02:20): swipes on the terminal canvas must never drag
        // the drawer open — gestures only while the drawer is open
        // (swipe-to-close), otherwise the menu button opens it.
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            WorkspaceDrawer(
                tabList = tabList,
                activeId = activeId,
                folderPath = folderPath,
                previewAlive = previewAlive,
                onTabSelect = { id -> store.setActive(id) },
                onCloseTab = { id -> tabsController.close(id) },
                onOpenKind = { kind ->
                    tabsController.open(kind)
                    scope.launch { drawerState.close() }
                },
                onPickFolder = {
                    scope.launch { drawerState.close() }
                    treeLauncher.launch(null)
                },
                onPreview = {
                    scope.launch { drawerState.close() }
                    togglePreview()
                },
                onSettings = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                },
                onBackSetup = {
                    scope.launch { drawerState.close() }
                    onBackToSetup()
                },
            )
        },
    ) {
        Scaffold(
            topBar = {
                // Part 2.1: ONE compact 52dp row below the status bar —
                // drawer + tab pills + `+` on the left, folder / Live
                // Preview (live green dot) / Settings on the right.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(52.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(onClick = { scope.launch { drawerState.open() } }) {
                        Icon(
                            painter = painterResource(DesignR.drawable.menu),
                            contentDescription = stringResource(R.string.workspace_menu),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(tabList, key = { it.id }) { tab ->
                            TopTabPill(
                                label = labelFor(tab.kind),
                                icon = iconFor(tab.kind),
                                selected = tab.id == activeId,
                                onClick = { store.setActive(tab.id) },
                                onClose = if (tabList.size > 1) {
                                    { tabsController.close(tab.id) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    // Device item 5: ONE `+` glyph (the old button drew
                    // the plus icon AND a "+" text). Pinned outside the
                    // pill list so it never scrolls away.
                    Surface(
                        onClick = { pickerOpen = true },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.plus),
                            contentDescription = stringResource(R.string.workspace_tab_add),
                            modifier = Modifier.padding(9.dp).size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { treeLauncher.launch(null) }) {
                        Icon(
                            painter = painterResource(DesignR.drawable.folder),
                            contentDescription = stringResource(R.string.workspace_folder),
                            tint = if (folderPath != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    IconButton(onClick = { togglePreview() }) {
                        Box {
                            Icon(
                                painter = painterResource(DesignR.drawable.monitor),
                                contentDescription = stringResource(R.string.workspace_preview),
                                tint = if (spectator.surface != SpectatorState.Surface.CLOSED) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            if (previewAlive) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 2.dp, y = (-2).dp)
                                        .size(8.dp)
                                        .background(Color(0xFF22C55E), CircleShape),
                                )
                            }
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painter = painterResource(DesignR.drawable.settings),
                            contentDescription = stringResource(R.string.workspace_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
        ) { padding ->
            // The terminal IS the workspace: multi-tab PTY over the
            // shared Shroot session (OpenCode default, `+` for the rest).
            TerminalWorkspace(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                tabsController = tabsController,
            )
        }
    }

    // Live Desktop / APK Preview — the working spectator subsystem.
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
                    val (next, _) = spectator.emergencyStop()
                    spectator = next
                    if (pkg != null) {
                        runCatching { ApkPackageManager.stop(pkg) }
                    }
                },
            )
        }
    }

    // `+` sheet: OpenCode / Claude Code / Codex / Ubuntu Shell.
    if (pickerOpen) {
        ModalBottomSheet(
            onDismissRequest = { pickerOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // OPENCODE_UPDATE is an action (visible upgrade run),
                // not a launcher — keep it out of the quick-add picker.
                TerminalTabKind.entries
                    .filter { it != TerminalTabKind.OPENCODE_UPDATE }
                    .forEach { kind ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(
                            painter = painterResource(iconFor(kind)),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = labelFor(kind),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    pickerOpen = false
                                    tabsController.open(kind)
                                },
                        )
                    }
                }
            }
        }
    }
}

/** Top-bar tab pill: brand icon + short label + optional × close. */
@Composable
private fun TopTabPill(
    label: String,
    icon: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onClose: (() -> Unit)?,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Device item 5: the pill icon must follow the pill's
            // content color (plain Image ignores it and rendered wrong
            // on the selected/unselected surfaces).
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = LocalContentColor.current,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
            if (onClose != null) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(22.dp),
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.x),
                        contentDescription = stringResource(R.string.workspace_close_tab),
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}

/**
 * Part 2.1 drawer: live tabs (active highlight + ×), agent
 * quick-launch, workspace folder row, Live Preview, Settings pinned at
 * the bottom (plus Back to setup for parity with the old menu).
 */
@Composable
private fun WorkspaceDrawer(
    tabList: List<ai.kubedroid.core.sandbox.TerminalTab>,
    activeId: Long,
    folderPath: String?,
    previewAlive: Boolean,
    onTabSelect: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onOpenKind: (TerminalTabKind) -> Unit,
    onPickFolder: () -> Unit,
    onPreview: () -> Unit,
    onSettings: () -> Unit,
    onBackSetup: () -> Unit,
) {
    ModalDrawerSheet {
        // Virtualized: open tabs + agent rows can exceed one screen.
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
                DrawerSection(stringResource(R.string.drawer_tabs))
                if (tabList.isEmpty()) {
                    Text(
                        text = stringResource(R.string.terminal_no_tabs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
            items(tabList, key = { it.id }) { tab ->
                val selected = tab.id == activeId
                Surface(
                    onClick = { onTabSelect(tab.id) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(
                            painter = painterResource(iconFor(tab.kind)),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = labelFor(tab.kind),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        if (tabList.size > 1) {
                            IconButton(
                                onClick = { onCloseTab(tab.id) },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    painter = painterResource(DesignR.drawable.x),
                                    contentDescription = stringResource(R.string.workspace_close_tab),
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.outline,
                                )
                            }
                        }
                    }
                }
            }

            item {
                DrawerSection(stringResource(R.string.drawer_agents))
            }
            // Action-only kind: never a drawer launcher entry.
            items(
                TerminalTabKind.entries
                    .filter { it != TerminalTabKind.OPENCODE_UPDATE },
            ) { kind ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenKind(kind) }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painter = painterResource(iconFor(kind)),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = labelFor(kind),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                    )
                }
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                DrawerRow(
                    icon = DesignR.drawable.folder,
                    title = stringResource(R.string.workspace_folder),
                    subtitle = folderPath?.substringAfterLast('/')
                        ?: stringResource(R.string.workspace_folder_isolated),
                    onClick = onPickFolder,
                )
                DrawerRow(
                    icon = DesignR.drawable.monitor,
                    title = stringResource(R.string.workspace_preview),
                    subtitle = if (previewAlive) "live" else null,
                    onClick = onPreview,
                )
                Spacer(Modifier.height(20.dp))
                DrawerRow(
                    icon = DesignR.drawable.settings,
                    title = stringResource(R.string.workspace_settings),
                    subtitle = null,
                    onClick = onSettings,
                )
                DrawerRow(
                    icon = DesignR.drawable.arrow_left,
                    title = stringResource(R.string.home_back_setup),
                    subtitle = null,
                    onClick = onBackSetup,
                )
            }
        }
    }
}

@Composable
private fun DrawerSection(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun DrawerRow(
    icon: Int,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
