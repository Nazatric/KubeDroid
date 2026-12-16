package dev.nazatric.kubedroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeDefaults
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.ui.WorkspaceEmptyState
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceIconView
import dev.nazatric.kubedroid.core.ui.WorkspaceModePill
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceTheme
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val viewModel = WorkspaceShellViewModel()
        setContent {
            val state by viewModel.state.collectAsState()
            WorkspaceTheme(darkTheme = state.darkTheme) {
                WorkspaceShell(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun WorkspaceShell(viewModel: WorkspaceShellViewModel) {
    val state by viewModel.state.collectAsState()
    val colors = WorkspaceThemeColors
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
    // unslop-anything-ignore drawer-nav: the three primary modes remain visible in this header.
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
                    onThemeToggle = viewModel::toggleTheme,
                    onNewSession = {
                        viewModel.createSession()
                        scope.launch { drawerState.close() }
                    },
                    onSessionSelected = {
                        viewModel.switchSession(it)
                        scope.launch { drawerState.close() }
                    },
                )
            }
        },
        scrimColor = Color.Black.copy(alpha = 0.52f),
    ) {
        Box(Modifier.fillMaxSize().background(colors.canvas)) {
            WorkspaceContent(
                state = state,
                modifier = Modifier.fillMaxSize().hazeSource(hazeState).padding(top = 88.dp, bottom = 104.dp),
            )
            FloatingWorkspaceHeader(
                mode = state.mode,
                hazeState = hazeState,
                blurStyle = blurStyle,
                onMenu = { scope.launch { drawerState.open() } },
                onMode = viewModel::switchMode,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            FloatingCommandDock(
                onSubmit = viewModel::submitMessage,
                hazeState = hazeState,
                blurStyle = blurStyle,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun FloatingWorkspaceHeader(
    mode: WorkspaceMode,
    hazeState: HazeState,
    blurStyle: HazeStyle,
    onMenu: () -> Unit,
    onMode: (WorkspaceMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    Row(
        modifier.fillMaxWidth().hazeEffect(state = hazeState, style = blurStyle)
            .background(colors.surface.copy(alpha = 0.28f))
            .statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.size(48.dp).tactileClickable(onClick = onMenu).semantics { contentDescription = "Open menu" },
            shape = WorkspaceShapes.composer,
            color = colors.surface.copy(alpha = 0.92f),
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

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun WorkspaceContent(state: WorkspaceShellState, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    val listState = rememberLazyListState()
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }
    if (state.mode == WorkspaceMode.Chat && state.messages.isNotEmpty()) {
        LazyColumn(
            modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp),
            state = listState,
            contentPadding = PaddingValues(top = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.messages, key = { it.id }) { message ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Surface(color = colors.surfaceRaised, shape = WorkspaceShapes.composer) {
                        Text(message.text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = colors.textPrimary)
                    }
                }
            }
        }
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
                        icon = WorkspaceIcons.TerminalWindow, title = "Terminal", message = "Ready in Phase 3.",
                    )
                    WorkspaceMode.Screen -> WorkspaceEmptyState(
                        icon = WorkspaceIcons.Monitor, title = "App Preview", message = "Ready in Phase 11.",
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun FloatingCommandDock(
    onSubmit: (String) -> Boolean,
    hazeState: HazeState,
    blurStyle: HazeStyle,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    var text by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    Row(
        modifier.fillMaxWidth()
            .hazeEffect(state = hazeState, style = blurStyle)
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(WorkspaceShapes.composer)
            .background(colors.surface.copy(alpha = 0.96f))
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = text,
            onValueChange = { text = it },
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
                if (onSubmit(text)) {
                    text = ""
                    focusManager.clearFocus()
                }
            }.semantics { contentDescription = "Send" },
            color = colors.accent,
            shape = WorkspaceShapes.pill,
        ) {
            Box(contentAlignment = Alignment.Center) {
                WorkspaceIconView(WorkspaceIcons.PaperPlaneRight, contentDescription = "Send")
            }
        }
    }
}

@Composable
private fun WorkspaceDrawer(
    sessions: List<dev.nazatric.kubedroid.core.agent.WorkspaceSession>,
    activeId: String?,
    darkTheme: Boolean,
    onThemeToggle: () -> Unit,
    onNewSession: () -> Unit,
    onSessionSelected: (String) -> Unit,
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
        Spacer(Modifier.size(24.dp))
        sessions.forEach { session ->
            val active = session.id == activeId
            Row(
                Modifier.fillMaxWidth().tactileClickable(onClick = { onSessionSelected(session.id) }).padding(vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (active) Box(Modifier.size(width = 3.dp, height = 24.dp).clip(CircleShape).background(colors.accent)) else Spacer(Modifier.size(width = 3.dp, height = 24.dp))
                Spacer(Modifier.size(14.dp))
                Text(session.title, color = if (active) colors.textPrimary else colors.textSecondary, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.padding(vertical = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // unslop-anything-ignore status-dot: one status marker paired with the actionable Ready label.
            Box(Modifier.size(8.dp).clip(CircleShape).background(colors.success))
            Text("Ready", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
