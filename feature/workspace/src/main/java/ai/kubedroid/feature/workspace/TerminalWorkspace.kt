package ai.kubedroid.feature.workspace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.core.sandbox.SandboxRuntime
import ai.kubedroid.core.sandbox.TerminalTabKind
import ai.kubedroid.core.sandbox.TerminalTabs
import ai.kubedroid.core.terminal.TerminalCanvas
import ai.kubedroid.core.terminal.TerminalSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class TerminalTab(
    val id: Long,
    val kind: TerminalTabKind,
    val session: TerminalSession? = null,
    val error: String? = null,
)

/**
 * Multi-tab terminal workspace: OpenCode / Claude Code / Codex / Ubuntu
 * Shell pills over the shared Shroot environment. Tabs stay alive while
 * hidden (the PTY readers keep pumping); opening retries until the guest
 * session is up; first-tap agent installs run visibly in the tab.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TerminalWorkspace(modifier: Modifier = Modifier) {
    val sandboxState by SandboxRuntime.state.collectAsStateWithLifecycle()
    val tabs = remember { mutableStateListOf<TerminalTab>() }
    var activeId by remember { mutableLongStateOf(-1L) }
    var pickerOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val engine = sandboxState.engine

    fun openTab(kind: TerminalTabKind) {
        val id = System.nanoTime()
        tabs += TerminalTab(id = id, kind = kind)
        activeId = id
        scope.launch {
            // Retry until the bootstrap brings the guest session up —
            // tabs opened straight after launch must not die on a race.
            var attempt = 0
            while (attempt < 120) {
                // Read the live flow: the captured `engine` from the
                // click composition is stale while bootstrap finishes.
                val current = SandboxRuntime.state.value.engine
                if (current == null) {
                    delay(500)
                    attempt++
                    continue
                }
                runCatching {
                    TerminalTabs.open(kind, current, rows = 24, cols = 80)
                }.onSuccess { session ->
                    val index = tabs.indexOfFirst { it.id == id }
                    if (index >= 0) {
                        tabs[index] = tabs[index].copy(session = session, error = null)
                    } else {
                        session.close()
                    }
                    return@launch
                }.onFailure { failure ->
                    if (attempt >= 3) {
                        val index = tabs.indexOfFirst { it.id == id }
                        if (index >= 0) {
                            tabs[index] = tabs[index].copy(
                                error = failure.message ?: "spawn failed",
                            )
                        }
                    }
                }
                delay(500)
                attempt++
            }
        }
    }

    fun closeTab(id: Long) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        val tab = tabs[index]
        tabs.removeAt(index)
        scope.launch { runCatching { tab.session?.close() } }
        if (activeId == id) {
            activeId = tabs.getOrNull(index.coerceAtMost(tabs.lastIndex))?.id ?: -1L
        }
    }

    // Default landing tab: OpenCode, once the engine is attached.
    LaunchedEffect(engine) {
        if (engine != null && tabs.isEmpty()) openTab(TerminalTabKind.OPENCODE)
    }

    val active = tabs.firstOrNull { it.id == activeId }

    Column(modifier = modifier.fillMaxSize()) {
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
                    label = labelFor(tab.kind),
                    selected = tab.id == activeId,
                    onClick = { activeId = tab.id },
                    onClose = if (tabs.size > 1) ({ closeTab(tab.id) }) else null,
                )
            }
            TextButton(onClick = { pickerOpen = true }) {
                Text(stringResource(R.string.terminal_tab_new), style = MaterialTheme.typography.labelLarge)
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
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
                    session = active.session,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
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
                        Text(labelFor(kind), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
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
