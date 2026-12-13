package ai.kubedroid.feature.workspace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.design.R as DesignR
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ai.kubedroid.core.agentbridge.FreeModelCatalog
import ai.kubedroid.core.agentbridge.ModelRef

/**
 * Unified model picker (Phase C1): searchable, FREE group first, auth
 * badge (FREE / API), context window and the thinking levels the model
 * actually supports — metadata-driven, never a hardcoded ladder.
 */
@Composable
fun ModelSheetContent(
    models: List<ModelRef>,
    selected: ModelRef?,
    onSelect: (ModelRef) -> Unit,
    onClose: () -> Unit,
    // P2: live-catalog failure line + Retry (never silently fake).
    catalogStatus: String? = null,
    onRetryCatalog: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    val needle = query.trim().lowercase()
    val filtered = if (needle.isEmpty()) {
        models
    } else {
        models.filter {
            it.displayName.lowercase().contains(needle) ||
                it.id.lowercase().contains(needle) ||
                it.provider.lowercase().contains(needle)
        }
    }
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
        if (catalogStatus != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                Text(
                    text = catalogStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRetryCatalog) {
                    Text(stringResource(R.string.sheet_models_retry))
                }
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.sheet_models_search)) },
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        if (models.isEmpty()) {
            Text(
                text = stringResource(R.string.sheet_models_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        } else if (filtered.isEmpty()) {
            Text(
                text = stringResource(R.string.sheet_models_no_match),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            // FREE (no-login catalog) always leads; then the rest.
            val grouped = filtered
                .sortedByDescending { it.provider == FreeModelCatalog.PROVIDER }
                // P1.3: `Gemini (API)` style headers for API-key groups.
                .groupBy { it.groupLabel ?: it.provider }
            for ((provider, providerModels) in grouped) {
                item(key = "header-$provider") {
                    // P2 A3: real provider brand mark beside every section.
                    val headerIcon = providerModels.firstOrNull()?.let { providerIconFor(it.provider) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        if (headerIcon != null) {
                            Image(
                                painter = painterResource(headerIcon),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = provider.ifEmpty { stringResource(R.string.sheet_models_default_provider) },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                items(items = providerModels, key = { "${it.provider}/${it.id}" }) { model ->
                    val levels = FreeModelCatalog.thinkingLevels(model)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(model) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = model.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            when (model.authSource) {
                                ai.kubedroid.core.agentbridge.AuthSource.FREE -> Text(
                                    text = stringResource(R.string.badge_free),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                                ai.kubedroid.core.agentbridge.AuthSource.ACCOUNT -> Text(
                                    text = stringResource(R.string.badge_account),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                ai.kubedroid.core.agentbridge.AuthSource.API_KEY -> Text(
                                    text = stringResource(R.string.badge_api),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (selected?.id == model.id && selected.provider == model.provider) {
                                Text(
                                    text = stringResource(R.string.badge_selected),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                        val meta = buildString {
                            model.contextWindow?.let {
                                append((it / 1000).toString())
                                append("K")
                            }
                            if (levels != null) {
                                if (isNotEmpty()) append("  ·  ")
                                append("thinking: ")
                                append(levels.joinToString("/") { level ->
                                    if (level == "medium") "med" else level
                                })
                            }
                        }
                        if (meta.isNotEmpty()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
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

/**
 * Phase B session/workspace drawer: the active workspace folder, New
 * Task, the engine switcher (OpenCode / Claude Code) and Settings —
 * everything the session menu owns, in one thumb-first sheet.
 */
@Composable
fun WorkspaceMenuSheet(
    workspacePath: String,
    engineLabel: String,
    onNewTask: () -> Unit,
    onSwitchEngine: (EngineId) -> Unit,
    onPickFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTerminal: () -> Unit,
    onClose: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text(
            text = stringResource(R.string.menu_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        MenuRow(
            icon = DesignR.drawable.folder,
            title = workspacePath,
            subtitle = stringResource(R.string.menu_workspace_folder),
            monospace = true,
            onClick = onClose,
        )
        MenuRow(
            icon = DesignR.drawable.plus,
            title = stringResource(R.string.menu_new_task),
            subtitle = stringResource(R.string.menu_new_task_hint),
            onClick = onNewTask,
        )
        MenuRow(
            icon = DesignR.drawable.terminal,
            title = stringResource(R.string.menu_pick_folder),
            subtitle = stringResource(R.string.menu_pick_folder_hint),
            onClick = onPickFolder,
        )
        Text(
            text = stringResource(R.string.menu_engine_section),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
        )
        val opencode = stringResource(R.string.engine_opencode)
        val claude = stringResource(R.string.engine_claude)
        MenuRow(
            icon = DesignR.drawable.box,
            title = opencode,
            selected = engineLabel == opencode,
            onClick = { onSwitchEngine(EngineId.OPENCODE) },
        )
        MenuRow(
            icon = DesignR.drawable.sparkles,
            title = claude,
            selected = engineLabel == claude,
            onClick = { onSwitchEngine(EngineId.CLAUDE_CODE) },
        )
        MenuRow(
            icon = DesignR.drawable.settings,
            title = stringResource(R.string.workspace_settings),
            onClick = onOpenSettings,
        )
        MenuRow(
            icon = DesignR.drawable.terminal,
            title = stringResource(R.string.b1_terminal_title),
            onClick = onOpenTerminal,
        )
    }
}

@Composable
private fun MenuRow(
    icon: Int,
    title: String,
    subtitle: String? = null,
    selected: Boolean = false,
    monospace: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                fontFamily = if (monospace) {
                    androidx.compose.ui.text.font.FontFamily.Monospace
                } else {
                    null
                },
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (selected) {
            Icon(
                painter = painterResource(DesignR.drawable.check),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
