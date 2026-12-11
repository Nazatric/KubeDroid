package ai.kubedroid.feature.settings

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.core.data.SettingsDefaults
import androidx.compose.material3.OutlinedTextField
import ai.kubedroid.core.data.SettingsRepository
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.data.VaultStore
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.feature.settings.inspector.InspectorSection
import ai.kubedroid.core.apksandbox.SpectatorState
import ai.kubedroid.feature.preview.LivePreviewSheet
import ai.kubedroid.feature.settings.inspector.InspectorViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

/**
 * Real, persisted settings: the OLED canvas toggle and the Material You
 * opt-in, plus device-true build/version facts and the bundled licenses.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    settingsRepository: SettingsRepository,
    onSandboxReset: () -> Unit = {},
) {
    val context = LocalContext.current
    val inspectorViewModel: InspectorViewModel = viewModel(
        factory = InspectorViewModel.factory(context),
    )
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = SettingsDefaults.defaultSettings(),
    )
    val scope = rememberCoroutineScope()
    var licensesOpen by remember { mutableStateOf(false) }
    // Read-only Live Spectator preview for a sandboxed APK (Inspector → Storage).
    var spectator by remember { mutableStateOf(SpectatorState()) }

    if (spectator.surface != SpectatorState.Surface.CLOSED) {
        ModalBottomSheet(
            onDismissRequest = { spectator = spectator.close() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            LivePreviewSheet(
                state = spectator,
                onSelectApk = { /* single-APK preview: stays on this surface */ },
                onSelectLinux = {
                    spectator = spectator.openLinux(System.currentTimeMillis())
                },
                onFrame = { spectator = spectator.onFrame(System.currentTimeMillis()) },
                onEmergencyStop = {
                    val pkg = spectator.apkPackage
                    val (next, plan) = spectator.emergencyStop()
                    spectator = next
                    if (plan.stopApk && pkg != null) {
                        runCatching { ai.kubedroid.core.apksandbox.ApkPackageManager.stop(pkg) }
                    }
                },
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(DesignR.drawable.arrow_left),
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // Provider-key fields sit at the list bottom: keep them
                // above the keyboard (M6 inset audit).
                .imePadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "section-appearance") {
                SectionHeader(stringResource(R.string.section_appearance))
            }
            item(key = "oled") {
                ToggleRow(
                    title = stringResource(R.string.oled_title),
                    description = stringResource(R.string.oled_desc),
                    checked = settings.oledDark,
                    enabled = true,
                    onCheckedChange = { value ->
                        scope.launch { settingsRepository.setOledDark(value) }
                    },
                )
            }
            item(key = "dynamic-color") {
                val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ToggleRow(
                    title = stringResource(R.string.dynamic_color_title),
                    description = if (dynamicAvailable) {
                        stringResource(R.string.dynamic_color_desc)
                    } else {
                        stringResource(R.string.dynamic_color_unavailable)
                    },
                    checked = settings.dynamicColor && dynamicAvailable,
                    enabled = dynamicAvailable,
                    onCheckedChange = { value ->
                        scope.launch { settingsRepository.setDynamicColor(value) }
                    },
                )
            }

            item(key = "section-agents") {
                SectionHeader(stringResource(R.string.section_agents))
            }
            item(key = "free-mode") {
                ToggleRow(
                    title = stringResource(R.string.free_mode_title),
                    description = stringResource(R.string.free_mode_desc),
                    checked = settings.freeModeOnly,
                    enabled = true,
                    onCheckedChange = { value ->
                        scope.launch { settingsRepository.setFreeModeOnly(value) }
                    },
                )
            }
            item(key = "provider-keys") {
                ProviderKeys(vault = remember { VaultStore(context).vault })
            }

            item(key = "section-inspector") {
                InspectorSection(
                    vm = inspectorViewModel,
                    onSandboxReset = onSandboxReset,
                    onPreviewApk = { pkg ->
                        spectator = SpectatorState()
                            .openApk(pkg, System.currentTimeMillis())
                    },
                )
            }
            item(key = "section-about") {
                SectionHeader(stringResource(R.string.section_about))
            }
            item(key = "version") {
                val packageInfo = remember(context) {
                    context.packageManager.getPackageInfo(context.packageName, 0)
                }
                InfoRow(
                    label = stringResource(R.string.label_version),
                    value = "${packageInfo.versionName} " +
                        "(${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(packageInfo)})",
                )
            }
            item(key = "build") {
                val isDebug = remember(context) {
                    (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                }
                InfoRow(
                    label = stringResource(R.string.label_build),
                    value = stringResource(
                        if (isDebug) R.string.build_debug else R.string.build_release,
                    ),
                )
            }
            item(key = "licenses") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { licensesOpen = true }
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(DesignR.drawable.info),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.label_licenses),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            painter = painterResource(DesignR.drawable.chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }

    if (licensesOpen) {
        LicensesDialog(onClose = { licensesOpen = false })
    }
}

/**
 * Provider credential rows — every value is sealed as AES-256-GCM
 * ciphertext in the keystore vault ([VaultStore]) and injected into the
 * OpenCode/Claude launch environment on boot ([ProviderConfigSync]).
 * Empty input deletes the stored secret.
 */
@Composable
private fun ProviderKeys(vault: ai.kubedroid.core.data.SecretVault) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SecretKeyRow(vault, VaultKeys.ANTHROPIC_API_KEY, R.string.key_anthropic, R.string.key_anthropic_hint)
        SecretKeyRow(vault, VaultKeys.DEEPSEEK_API_KEY, R.string.key_deepseek, R.string.key_api_hint)
        SecretKeyRow(vault, VaultKeys.OPENAI_API_KEY, R.string.key_openai, R.string.key_api_hint)
        SecretKeyRow(vault, VaultKeys.OPENROUTER_API_KEY, R.string.key_openrouter, R.string.key_api_hint)
        SecretKeyRow(vault, VaultKeys.GEMINI_API_KEY, R.string.key_gemini, R.string.key_api_hint)
        CustomEndpointRow(vault)
    }
}

/** One password-style key field with Save; blank input wipes the secret. */
@Composable
private fun SecretKeyRow(
    vault: ai.kubedroid.core.data.SecretVault,
    vaultKey: String,
    labelRes: Int,
    hintRes: Int,
) {
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelLarge,
        )
        OutlinedTextField(
            value = key,
            onValueChange = { key = it; saved = false },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            placeholder = { Text(stringResource(hintRes)) },
            textStyle = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        if (key.isBlank()) {
                            vault.delete(vaultKey)
                        } else {
                            vault.set(vaultKey, key.trim())
                        }
                        saved = true
                        key = ""
                    }
                },
            ) {
                Text(stringResource(R.string.key_save))
            }
            if (saved) {
                Text(
                    text = stringResource(R.string.key_saved),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
    }
}

/** Custom OpenAI-compatible endpoint: visible base URL + sealed key. */
@Composable
private fun CustomEndpointRow(vault: ai.kubedroid.core.data.SecretVault) {
    val scope = rememberCoroutineScope()
    var baseUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.key_custom_title),
            style = MaterialTheme.typography.labelLarge,
        )
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; saved = false },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.key_custom_base_hint)) },
            textStyle = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it; saved = false },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            placeholder = { Text(stringResource(R.string.key_api_hint)) },
            textStyle = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        if (baseUrl.isBlank()) {
                            vault.delete(VaultKeys.CUSTOM_OPENAI_BASE_URL)
                            vault.delete(VaultKeys.CUSTOM_OPENAI_API_KEY)
                        } else {
                            vault.set(VaultKeys.CUSTOM_OPENAI_BASE_URL, baseUrl.trim())
                            if (apiKey.isNotBlank()) {
                                vault.set(VaultKeys.CUSTOM_OPENAI_API_KEY, apiKey.trim())
                            }
                        }
                        saved = true
                        baseUrl = ""
                        apiKey = ""
                    }
                },
            ) {
                Text(stringResource(R.string.key_save))
            }
            if (saved) {
                Text(
                    text = stringResource(R.string.key_saved),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(108.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun LicensesDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.licenses_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.license_kubedroid), style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text(stringResource(R.string.license_jetbrains_mono), style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text(stringResource(R.string.license_roboto_flex), style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text(stringResource(R.string.license_lucide), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.licenses_close))
            }
        },
    )
}
