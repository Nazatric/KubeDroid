package ai.kubedroid.feature.workspace

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.kubedroid.core.terminal.KeysRowKey
import ai.kubedroid.core.terminal.KeysRowState
import ai.kubedroid.core.terminal.TerminalSession
import com.johnan.terminal.core.TerminalCell

/** Pills of the quick bar — one entry per TUI action. */
enum class QuickPill { MODELS, CONNECT, BUILD_PLAN, THINKING, COMMANDS, SESSIONS, ATTACH, COPY, KEYS }

/**
 * Quick bar under the terminal: OpenCode leader sequences as one-tap
 * pills, plus the file-attach / copy / keys-row toggles.
 */
@Composable
internal fun TerminalQuickBar(
    onPill: (QuickPill) -> Unit,
    keysVisible: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuickPill.entries.forEach { pill ->
            PillChip(
                label = stringResource(pill.labelRes()),
                selected = pill == QuickPill.KEYS && keysVisible,
                onClick = { onPill(pill) },
            )
        }
    }
}

/**
 * The ⌨ Keys row: Esc / Tab / arrows / Ctrl+C / Enter / Paste, with Ctrl
 * and Alt as tap-once (one-shot) + double-tap-lock modifiers. Sequences
 * are produced by [KeysRowState]; Paste hands the clipboard to the caller.
 */
@Composable
internal fun TerminalKeysRow(
    state: KeysRowState,
    applicationCursor: () -> Boolean,
    onSequence: (String) -> Unit,
    onPaste: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyChip("Esc") { state.press(KeysRowKey.ESC, applicationCursor())?.let(onSequence) }
        KeyChip("Tab") { state.press(KeysRowKey.TAB, applicationCursor())?.let(onSequence) }
        KeyChip(
            "Ctrl",
            filled = state.ui.ctrlLocked,
            pending = state.ui.ctrlPending,
            onClick = { state.tapCtrl() },
        )
        KeyChip(
            "Alt",
            filled = state.ui.altLocked,
            pending = state.ui.altPending,
            onClick = { state.tapAlt() },
        )
        KeyChip("\u2190") { state.press(KeysRowKey.LEFT, applicationCursor())?.let(onSequence) }
        KeyChip("\u2191") { state.press(KeysRowKey.UP, applicationCursor())?.let(onSequence) }
        KeyChip("\u2193") { state.press(KeysRowKey.DOWN, applicationCursor())?.let(onSequence) }
        KeyChip("\u2192") { state.press(KeysRowKey.RIGHT, applicationCursor())?.let(onSequence) }
        KeyChip("Ctrl+C") { state.press(KeysRowKey.CTRL_C, applicationCursor())?.let(onSequence) }
        KeyChip("Enter") { state.press(KeysRowKey.ENTER, applicationCursor())?.let(onSequence) }
        KeyChip("Paste", onClick = onPaste)
    }
}

/**
 * Copy sheet: the scrollback + screen as selectable text (long-press →
 * native selection → copy) with an explicit "Copy all" for the whole
 * transcript. [onCopyAll] receives the plain-text rendering.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TerminalCopySheet(
    session: TerminalSession,
    onCopyAll: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val screen by session.emulator.screenState.collectAsState()
    val transcript = remember(screen) { buildTranscript(screen.scrollback, screen.rows) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(modifier = Modifier.padding(bottom = 24.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.terminal_copy_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = { onCopyAll(transcript) }) {
                    Text(stringResource(R.string.terminal_copy_all))
                }
            }
            SelectionContainer {
                Text(
                    text = transcript,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    ),
                )
            }
        }
    }
}

/** Plain-text rendering of scrollback + visible rows (wide spacers dropped). */
internal fun buildTranscript(
    scrollback: List<Array<TerminalCell>>,
    rows: List<Array<TerminalCell>>,
): String = buildString {
    fun appendRow(row: Array<TerminalCell>) {
        row.joinTo(this, separator = "") { cell ->
            if (cell.isWideSpacer) "" else cell.glyphString()
        }
        append('\n')
    }
    scrollback.forEach(::appendRow)
    rows.forEach(::appendRow)
}.trimEnd()

@Composable
private fun QuickPill.labelRes(): Int = when (this) {
    QuickPill.MODELS -> R.string.terminal_pill_models
    QuickPill.CONNECT -> R.string.terminal_pill_connect
    QuickPill.BUILD_PLAN -> R.string.terminal_pill_build
    QuickPill.THINKING -> R.string.terminal_pill_thinking
    QuickPill.COMMANDS -> R.string.terminal_pill_commands
    QuickPill.SESSIONS -> R.string.terminal_pill_sessions
    QuickPill.ATTACH -> R.string.terminal_pill_attach
    QuickPill.COPY -> R.string.terminal_pill_copy
    QuickPill.KEYS -> R.string.terminal_pill_keys
}

@Composable
private fun PillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun KeyChip(
    label: String,
    filled: Boolean = false,
    pending: Boolean = false,
    onClick: () -> Unit,
) {
    val background = when {
        filled -> MaterialTheme.colorScheme.primary
        pending -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = background,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = when {
                filled -> MaterialTheme.colorScheme.onPrimary
                pending -> MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
        )
    }
}
