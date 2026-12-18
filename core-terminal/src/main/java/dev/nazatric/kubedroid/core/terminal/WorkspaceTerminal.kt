package dev.nazatric.kubedroid.core.terminal

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.nazatric.kubedroid.core.ui.WorkspaceShapes
import dev.nazatric.kubedroid.core.ui.WorkspaceThemeColors
import dev.nazatric.kubedroid.core.ui.tactileClickable
import org.connectbot.terminal.Terminal

@OptIn(ExperimentalHazeApi::class)
@Composable
fun WorkspaceTerminal(
    controller: TerminalSessionController,
    darkTheme: Boolean,
    hazeState: HazeState,
    blurStyle: HazeStyle,
    onPasteRequest: () -> Unit,
    onHyperlinkClick: (String) -> Unit,
    showInstallToolsOffer: Boolean = false,
    onInstallTools: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val sessionState by controller.state.collectAsState()
    val oauthUrl by controller.oauthUrl.collectAsState()
    val colors = WorkspaceThemeColors
    val scheme = TerminalColorSchemes.forTheme(darkTheme)
    val emulator = controller.emulator
    var resumeCount by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeCount++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(controller, emulator, scheme, resumeCount) { controller.applyColorScheme(scheme) }
    val focusRequester = androidx.compose.runtime.remember(controller) { FocusRequester() }

    Column(
        modifier.fillMaxSize().background(colors.canvas)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .imePadding().navigationBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().weight(1f).background(colors.canvas)) {
            if (emulator != null) {
                Terminal(
                    terminalEmulator = emulator,
                    modifier = Modifier.fillMaxSize(),
                    typeface = Typeface.MONOSPACE,
                    initialFontSize = 11.sp,
                    minFontSize = 8.sp,
                    maxFontSize = 24.sp,
                    backgroundColor = Color(scheme.background),
                    foregroundColor = Color(scheme.foreground),
                    keyboardEnabled = true,
                    showSoftKeyboard = controller.autoShowKeyboard,
                    focusRequester = focusRequester,
                    modifierManager = controller.modifiers,
                    onPasteRequest = onPasteRequest,
                    onHyperlinkClick = onHyperlinkClick,
                )
            }
            oauthUrl?.let { url ->
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp).heightIn(min = 48.dp)
                        .tactileClickable(onClick = { onHyperlinkClick(url); controller.dismissOAuthUrl() }),
                    color = colors.surfaceRaised,
                    shape = WorkspaceShapes.pill,
                ) {
                    Text("Open sign-in in browser", color = colors.textPrimary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
            if (sessionState is TerminalSessionState.EXITED || sessionState is TerminalSessionState.ERROR) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    color = colors.surfaceRaised,
                    shape = WorkspaceShapes.pill,
                ) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Shell ended", color = colors.textPrimary, modifier = Modifier.padding(horizontal = 8.dp))
                        Surface(
                            modifier = Modifier.heightIn(min = 48.dp).tactileClickable(onClick = controller::restart),
                            color = colors.accent,
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            Text("Restart", color = colors.onAccent, modifier = Modifier.padding(horizontal = 17.dp, vertical = 12.dp))
                        }
                    }
                }
            }
            if (emulator == null && sessionState == TerminalSessionState.IDLE) {
                Column(Modifier.fillMaxSize().background(colors.canvas), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    Text("Starting shell", color = colors.textSecondary)
                }
            }
        }
        if (showInstallToolsOffer) {
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
                    .heightIn(min = 48.dp).tactileClickable(onClick = onInstallTools),
                color = colors.surfaceRaised,
                shape = WorkspaceShapes.pill,
                border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Text("Install git & node", color = colors.textPrimary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        TerminalKeyBar(
            emulator = emulator,
            modifiers = controller.modifiers,
            onControlC = {
                controller.send(StickyModifierState.controlCBytes())
                controller.modifiers.clearTransients()
            },
            onPaste = onPasteRequest,
            hazeState = hazeState,
            blurStyle = blurStyle,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
