package ai.kubedroid.feature.workspace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.design.R as DesignR

/**
 * Composer: multiline draft, attachment copier (ACTION_OPEN_DOCUMENT result
 * already staged into the jail), slash-command entry, and the send/stop
 * morph button. Draft text survives streaming; Stop aborts the live turn.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Composer(
    streaming: Boolean,
    canSend: Boolean,
    draftAttachments: List<String>,
    onClearAttachments: () -> Unit,
    onAttachClick: () -> Unit,
    onSend: (String) -> Boolean,
    onStop: () -> Unit,
    onSlash: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        if (draftAttachments.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 6.dp),
            ) {
                for (name in draftAttachments) {
                    androidx.compose.material3.SuggestionChip(
                        onClick = onClearAttachments,
                        label = {
                            Text(
                                text = name.substringAfterLast('/'),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilledTonalIconButton(onClick = onSlash) {
                Icon(
                    painter = painterResource(DesignR.drawable.terminal),
                    contentDescription = stringResource(R.string.composer_slash),
                )
            }
            FilledTonalIconButton(onClick = onAttachClick) {
                Icon(
                    painter = painterResource(DesignR.drawable.paperclip),
                    contentDescription = stringResource(R.string.composer_attach),
                )
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp, max = 160.dp),
                placeholder = {
                    Text(
                        text = stringResource(R.string.composer_hint),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                minLines = 1,
                maxLines = 6,
            )
            if (streaming) {
                FilledIconButton(
                    onClick = onStop,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.square),
                        contentDescription = stringResource(R.string.composer_stop),
                    )
                }
            } else {
                FilledIconButton(
                    onClick = {
                        if (canSend && draft.isNotBlank() && onSend(draft)) {
                            draft = ""
                        }
                    },
                    enabled = canSend && draft.isNotBlank(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.send),
                        contentDescription = stringResource(R.string.composer_send),
                    )
                }
            }
        }
    }
}
