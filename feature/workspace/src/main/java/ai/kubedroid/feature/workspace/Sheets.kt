package ai.kubedroid.feature.workspace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.agentbridge.ModelRef

/** Model picker: provider-grouped list, FREE badges from the upstream rule. */
@Composable
fun ModelSheetContent(
    models: List<ModelRef>,
    selected: ModelRef?,
    onSelect: (ModelRef) -> Unit,
    onClose: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Text(
                text = stringResource(R.string.sheet_models),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.action_close))
            }
        }
        if (models.isEmpty()) {
            Text(
                text = stringResource(R.string.sheet_models_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            val grouped = models.groupBy { it.provider }
            for ((provider, providerModels) in grouped) {
                item(key = "header-$provider") {
                    Text(
                        text = provider.ifEmpty { stringResource(R.string.sheet_models_default_provider) },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                items(items = providerModels, key = { "${it.provider}/${it.id}" }) { model ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(model) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = model.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (model.isFree) {
                            Text(
                                text = stringResource(R.string.badge_free),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                        if (selected?.id == model.id && selected.provider == model.provider) {
                            Text(
                                text = stringResource(R.string.badge_selected),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            item(key = "divider-end") { HorizontalDivider() }
        }
    }
}

/**
 * Slash sheet: real actions (`/models`, `/clear`, `/compact`, `/init`) plus
 * skills discovered from the container's `/root/.agents/skills`.
 */
@Composable
fun SlashSheetContent(
    skills: List<String>,
    onModels: () -> Unit,
    onClear: () -> Unit,
    onCompact: () -> Unit,
    onInit: () -> Unit,
    onSkill: (String) -> Unit,
    onClose: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Text(
                text = stringResource(R.string.sheet_slash),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.action_close))
            }
        }
        SlashRow("/models", stringResource(R.string.slash_models_desc), onModels)
        SlashRow("/clear", stringResource(R.string.slash_clear_desc), onClear)
        SlashRow("/compact", stringResource(R.string.slash_compact_desc), onCompact)
        SlashRow("/init", stringResource(R.string.slash_init_desc), onInit)
        if (skills.isNotEmpty()) {
            Text(
                text = stringResource(R.string.slash_skills_header),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            for (skill in skills) {
                SlashRow(skill, stringResource(R.string.slash_skill_desc), { onSkill(skill) })
            }
        }
        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SlashRow(command: String, description: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = command,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
