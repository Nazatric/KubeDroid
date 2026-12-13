package ai.kubedroid.feature.workspace

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.sandbox.ShellLine

/**
 * P2 B1: the Terminal as a dedicated bottom sheet — replaces the
 * permanent `Raw shell` bar that used to sit above the composer. Live
 * tail of `SandboxRuntime.shellLines` + an input that runs through
 * `SandboxRuntime.runShell`, auto-scrolling to the newest line.
 */
@Composable
fun TerminalSheet(
    lines: List<ShellLine>,
    onRun: (String) -> Unit,
    onClose: () -> Unit,
) {
    var command by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1)
    }
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Icon(
                painter = painterResource(DesignR.drawable.terminal),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.b1_terminal_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(
                    painter = painterResource(DesignR.drawable.x),
                    contentDescription = stringResource(R.string.action_close),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .padding(horizontal = 12.dp),
        ) {
            items(lines, key = { it.id }) { line ->
                Text(
                    text = line.text,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = stringResource(R.string.b1_terminal_title),
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
                textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    if (command.isNotBlank()) {
                        onRun(command)
                        command = ""
                    }
                },
                enabled = command.isNotBlank(),
            ) {
                Icon(
                    painter = painterResource(DesignR.drawable.send),
                    contentDescription = stringResource(R.string.composer_send),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
