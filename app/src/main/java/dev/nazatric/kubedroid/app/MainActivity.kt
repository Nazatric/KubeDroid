package dev.nazatric.kubedroid.app

import android.os.Bundle
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
import dev.nazatric.kubedroid.core.agent.WorkspaceMode
import dev.nazatric.kubedroid.core.ui.WorkspaceEmptyState
import dev.nazatric.kubedroid.core.ui.WorkspaceIcons
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceTheme
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WorkspaceApp(window) }
    }
}

@Composable
private fun WorkspaceApp(window: Window) {
    val viewModel = remember { WorkspaceShellViewModel() }
    val state by viewModel.state.collectAsState()
    SideEffect {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = !state.isDarkTheme
        insetsController.isAppearanceLightNavigationBars = !state.isDarkTheme
    }
    WorkspaceTheme(darkTheme = state.isDarkTheme) {
        WorkspaceShell(state = state, viewModel = viewModel)
    }
}

@Composable
private fun WorkspaceShell(state: WorkspaceShellState, viewModel: WorkspaceShellViewModel) {
    val colors = WorkspaceThemeColors
    val hazeState = rememberHazeState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(304.dp),
                drawerContainerColor = colors.surfaceLow,
            ) {
                WorkspaceDrawer(
                    state = state,
                    onThemeToggle = viewModel::toggleTheme,
                    onNewSession = {
                        viewModel.createSession()
                        coroutineScope.launch { drawerState.close() }
                    },
                    onSessionSelected = { id ->
                        viewModel.switchSession(id)
                        coroutineScope.launch { drawerState.close() }
                    },
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas)
                .hazeSource(hazeState)
                .imePadding(),
        ) {
            FloatingWorkspaceHeader(
                mode = state.activeSession.mode,
                hazeState = hazeState,
                onDrawerClick = { coroutineScope.launch { drawerState.open() } },
                onModeSelected = viewModel::switchMode,
            )
            WorkspaceBody(state = state, modifier = Modifier.weight(1f))
            if (state.activeSession.mode == WorkspaceMode.Chat) {
                FloatingCommandDock(
                    onSend = viewModel::submitMessage,
                    hazeState = hazeState,
                    modifier = Modifier.navigationBarsPadding(),
                )
            } else {
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
private fun FloatingWorkspaceHeader(
    mode: WorkspaceMode,
    hazeState: dev.chrisbanes.haze.HazeState,
    onDrawerClick: () -> Unit,
    onModeSelected: (WorkspaceMode) -> Unit,
) {
    val colors = WorkspaceThemeColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(WorkspaceShapes.composer)
            .background(colors.surface.copy(alpha = 0.94f))
            .hazeEffect(state = hazeState, style = HazeMaterials.thin(colors.surface))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = onDrawerClick, modifier = Modifier.size(48.dp)) {
            Icon(WorkspaceIcons.SidebarSimple, contentDescription = "Open sessions", tint = colors.textPrimary)
        }
        Row(
            modifier = Modifier
                .clip(WorkspaceShapes.pill)
                .background(colors.surfaceLow)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ModeTab("Chat", WorkspaceIcons.Chat, mode == WorkspaceMode.Chat) { onModeSelected(WorkspaceMode.Chat) }
            ModeTab("Terminal", WorkspaceIcons.Terminal, mode == WorkspaceMode.Terminal) { onModeSelected(WorkspaceMode.Terminal) }
            ModeTab("Screen", WorkspaceIcons.Screen, mode == WorkspaceMode.Screen) { onModeSelected(WorkspaceMode.Screen) }
        }
        Spacer(Modifier.width(4.dp))
    }
}

@Composable
private fun ModeTab(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val colors = WorkspaceThemeColors
    val background by animateColorAsState(
        targetValue = if (selected) colors.surfaceRaised else Color.Transparent,
        label = "mode background",
    )
    val scale by animateFloatAsState(if (selected) 1f else 0.97f, animationSpec = dev.nazatric.kubedroid.core.ui.WorkspaceMotion.SnappySpring, label = "mode scale")
    Row(
        modifier = Modifier
            .clip(WorkspaceShapes.pill)
            .background(background)
            .scale(scale)
            .tactileClickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) colors.accent else colors.textSecondary, modifier = Modifier.size(16.dp))
        Text(label, color = if (selected) colors.textPrimary else colors.textSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun WorkspaceBody(state: WorkspaceShellState, modifier: Modifier = Modifier) {
    val colors = WorkspaceThemeColors
    when (state.activeSession.mode) {
        WorkspaceMode.Chat -> {
            if (state.messages.isEmpty()) {
                Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    WorkspaceEmptyState(
                        title = "Start a session",
                        message = "Type below to test the workspace.",
                        icon = WorkspaceIcons.Chat,
                    )
                }
            } else {
                LazyColumn(
                    modifier = modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Surface(
                                color = colors.surfaceRaised,
                                shape = WorkspaceShapes.panel,
                                modifier = Modifier.fillMaxWidth(0.88f),
                            ) {
                                Text(
                                    text = message.text,
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        WorkspaceMode.Terminal -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            WorkspaceEmptyState("Terminal", "Ready in Phase 3.", WorkspaceIcons.Terminal)
        }
        WorkspaceMode.Screen -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            WorkspaceEmptyState("App Preview", "Ready in Phase 11.", WorkspaceIcons.Screen)
        }
    }
}

@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
private fun FloatingCommandDock(
    onSend: (String) -> Unit,
    hazeState: dev.chrisbanes.haze.HazeState,
    modifier: Modifier = Modifier,
) {
    val colors = WorkspaceThemeColors
    var text by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    fun submit() {
        if (text.isNotBlank()) {
            onSend(text)
            text = ""
            focusManager.clearFocus()
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(WorkspaceShapes.composer)
            .background(colors.surface.copy(alpha = 0.97f))
            .hazeEffect(state = hazeState, style = HazeMaterials.thin(colors.surface))
            .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f).padding(vertical = 13.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            decorationBox = { innerTextField ->
                Box {
                    if (text.isEmpty()) Text("Ask or type anything...", color = colors.textMuted)
                    innerTextField()
                }
            },
        )
        IconButton(
            onClick = { submit() },
            modifier = Modifier
                .size(48.dp)
                .clip(WorkspaceShapes.pill)
                .background(colors.accent),
        ) {
            Icon(WorkspaceIcons.Send, contentDescription = "Send", tint = colors.onAccent)
        }
    }
}

@Composable
private fun WorkspaceDrawer(
    state: WorkspaceShellState,
    onThemeToggle: () -> Unit,
    onNewSession: () -> Unit,
    onSessionSelected: (String) -> Unit,
) {
    val colors = WorkspaceThemeColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("KubeDroid", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
            IconButton(onClick = onThemeToggle, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (state.isDarkTheme) WorkspaceIcons.Sun else WorkspaceIcons.Moon,
                    contentDescription = if (state.isDarkTheme) "Switch to light theme" else "Switch to dark theme",
                    tint = colors.textPrimary,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onNewSession,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = WorkspaceShapes.panel,
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
        ) {
            Icon(WorkspaceIcons.Plus, contentDescription = "New session", modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("New Session", fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(24.dp))
        state.sessions.forEach { session ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(WorkspaceShapes.panel)
                    .tactileClickable(onClick = { onSessionSelected(session.id) })
                    .padding(vertical = 15.dp, horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (session.id == state.activeSessionId) {
                    Box(Modifier.size(width = 3.dp, height = 22.dp).clip(CircleShape).background(colors.accent))
                    Spacer(Modifier.width(12.dp))
                }
                Text(session.title, color = colors.textPrimary)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(colors.success))
            Text("Ready", color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
