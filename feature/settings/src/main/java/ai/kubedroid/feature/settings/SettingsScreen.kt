package ai.kubedroid.feature.settings

import android.content.pm.ApplicationInfo
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.kubedroid.core.data.CrashLog
import ai.kubedroid.core.data.SettingsDefaults
import ai.kubedroid.core.data.SettingsRepository
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.data.VaultStore
import ai.kubedroid.core.design.R as DesignR
import ai.kubedroid.core.apksandbox.SpectatorState
import ai.kubedroid.feature.preview.LivePreviewSheet
import ai.kubedroid.feature.settings.inspector.ApksTab
import ai.kubedroid.feature.settings.inspector.InspectorActionMessages
import ai.kubedroid.feature.settings.inspector.InspectorConfigDialog
import ai.kubedroid.feature.settings.inspector.InspectorSnapshotResetDialogs
import ai.kubedroid.feature.settings.inspector.InspectorTab
import ai.kubedroid.feature.settings.inspector.InspectorViewModel
import ai.kubedroid.feature.settings.inspector.McpTab
import ai.kubedroid.feature.settings.inspector.SkillsTab
import ai.kubedroid.feature.settings.inspector.StorageTab
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Material 3 Expressive settings hub (device report PART 2): a
 * LazyColumn of grouped navigation rows — each opening a dedicated
 * sub-page with its own TopAppBar + Back. No single scroll wall: the
 * six pages are Appearance, Providers & Auth, Extensions & MCPs,
 * Sandbox & Tools, Sandboxed APKs, and About & Diagnostics.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    settingsRepository: SettingsRepository,
    onSandboxReset: () -> Unit = {},
    onOpenPreflight: () -> Unit = {},
    initialRoute: SettingsRoute = SettingsRoute.HUB,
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
    // Read-only Live Spectator preview for a sandboxed APK (APKS page).
    var spectator by remember { mutableStateOf(SpectatorState()) }

    // Sub-route: plain enum name (Bundle-safe), reduced by SettingsNav rules.
    var routeName by rememberSaveable { mutableStateOf(initialRoute.name) }
    val route = SettingsRoute.entries.firstOrNull { it.name == routeName }
        ?: SettingsRoute.HUB
    fun navigate(target: SettingsRoute) {
        routeName = SettingsNavState(SettingsRoute.HUB).open(target).route.name
    }

    // P1.6-b4: which provider's dedicated auth page is open (plain
    // string — Bundle-safe like routeName).
    var providerArg by rememberSaveable { mutableStateOf("") }
    fun navigateToProvider(loginId: String) {
        providerArg = loginId
        navigate(SettingsRoute.PROVIDER_AUTH)
    }
    BackHandler(enabled = route != SettingsRoute.HUB) {
        routeName = SettingsRoute.HUB.name
    }

    when (route) {
        SettingsRoute.HUB -> SettingsHub(onNavigate = ::navigate)
        SettingsRoute.APPEARANCE -> SubPage(
            title = stringResource(R.string.section_appearance),
            onBack = { routeName = SettingsRoute.HUB.name },
        ) {
            AppearanceContent(settings = settings, repository = settingsRepository, scope = scope)
        }
        SettingsRoute.PROVIDERS -> SubPage(
            title = stringResource(R.string.settings_providers),
            onBack = { routeName = SettingsRoute.HUB.name },
        ) {
            ProvidersContent(
                settings = settings,
                repository = settingsRepository,
                scope = scope,
                onOpenProvider = { loginId -> navigateToProvider(loginId) },
            )
        }
        SettingsRoute.PROVIDER_AUTH -> {
            val providerTitleRes = accountRows
                .firstOrNull { it.loginId == providerArg }
                ?.titleRes ?: R.string.settings_providers
            SubPage(
                title = stringResource(providerTitleRes),
                onBack = { routeName = SettingsRoute.HUB.name },
            ) {
                ProviderAuthContent(
                    providerId = providerArg,
                    inspectorVm = inspectorViewModel,
                    scope = scope,
                )
            }
        }
        SettingsRoute.EXTENSIONS -> SubPage(
            title = stringResource(R.string.settings_extensions),
            onBack = { routeName = SettingsRoute.HUB.name },
        ) {
            ExtensionsContent(vm = inspectorViewModel)
        }
        SettingsRoute.SANDBOX -> SubPage(
            title = stringResource(R.string.settings_sandbox_tools),
            onBack = { routeName = SettingsRoute.HUB.name },
        ) {
            SandboxContent(vm = inspectorViewModel, onSandboxReset = onSandboxReset)
        }
        SettingsRoute.APKS -> SubPage(
            title = stringResource(R.string.settings_sandboxed_apks),
            onBack = { routeName = SettingsRoute.HUB.name },
        ) {
            ApksContent(
                vm = inspectorViewModel,
                onPreviewApk = { pkg ->
                    spectator = SpectatorState().openApk(pkg, System.currentTimeMillis())
                },
            )
        }
        SettingsRoute.ABOUT -> SubPage(
            title = stringResource(R.string.settings_about_diag),
            onBack = { routeName = SettingsRoute.HUB.name },
        ) {
            AboutContent(
                context = context,
                onOpenPreflight = onOpenPreflight,
                onOpenLicenses = { licensesOpen = true },
            )
        }
    }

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

    if (licensesOpen) {
        LicensesDialog(onClose = { licensesOpen = false })
    }
}

// -------------------------------------------------------------------- hub

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsHub(onNavigate: (SettingsRoute) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    // Closed by the caller's BackHandler; keeps the hub
                    // consistent with sub-page top bars.
                    IconButton(onClick = { onNavigate(SettingsRoute.HUB) }) {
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
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "appearance") {
                SettingsNavRow(
                    icon = DesignR.drawable.palette,
                    title = stringResource(R.string.section_appearance),
                    subtitle = stringResource(R.string.settings_appearance_sub),
                    onClick = { onNavigate(SettingsRoute.APPEARANCE) },
                )
            }
            item(key = "providers") {
                SettingsNavRow(
                    icon = DesignR.drawable.key,
                    title = stringResource(R.string.settings_providers),
                    subtitle = stringResource(R.string.settings_providers_sub),
                    onClick = { onNavigate(SettingsRoute.PROVIDERS) },
                )
            }
            item(key = "extensions") {
                SettingsNavRow(
                    icon = DesignR.drawable.puzzle,
                    title = stringResource(R.string.settings_extensions),
                    subtitle = stringResource(R.string.settings_extensions_sub),
                    onClick = { onNavigate(SettingsRoute.EXTENSIONS) },
                )
            }
            item(key = "sandbox") {
                SettingsNavRow(
                    icon = DesignR.drawable.box,
                    title = stringResource(R.string.settings_sandbox_tools),
                    subtitle = stringResource(R.string.settings_sandbox_tools_sub),
                    onClick = { onNavigate(SettingsRoute.SANDBOX) },
                )
            }
            item(key = "apks") {
                SettingsNavRow(
                    icon = DesignR.drawable.packages,
                    title = stringResource(R.string.settings_sandboxed_apks),
                    subtitle = stringResource(R.string.settings_sandboxed_apks_sub),
                    onClick = { onNavigate(SettingsRoute.APKS) },
                )
            }
            item(key = "about") {
                SettingsNavRow(
                    icon = DesignR.drawable.info,
                    title = stringResource(R.string.settings_about_diag),
                    subtitle = stringResource(R.string.settings_about_diag_sub),
                    onClick = { onNavigate(SettingsRoute.ABOUT) },
                )
            }
        }
    }
}

/** One hub navigation row: Lucide icon, title, 1-line subtitle, chevron. */
@Composable
private fun SettingsNavRow(
    icon: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Icon(
                painter = painterResource(DesignR.drawable.chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Shared scaffold for every sub-page: own TopAppBar + Back + scroll. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubPage(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            content()
        }
    }
}

// ------------------------------------------------------------- appearance

@Composable
private fun AppearanceContent(
    settings: ai.kubedroid.core.data.UserSettings,
    repository: SettingsRepository,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    ToggleRow(
        title = stringResource(R.string.oled_title),
        description = stringResource(R.string.oled_desc),
        checked = settings.oledDark,
        enabled = true,
        onCheckedChange = { value ->
            scope.launch { repository.setOledDark(value) }
        },
    )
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
            scope.launch { repository.setDynamicColor(value) }
        },
    )
    SectionHeader(stringResource(R.string.section_appearance))
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ColorSwatch(scheme.background, stringResource(R.string.appearance_swatch_background))
        ColorSwatch(scheme.surface, stringResource(R.string.appearance_swatch_surface))
        ColorSwatch(scheme.primary, stringResource(R.string.appearance_swatch_accent))
    }
}

@Composable
private fun ColorSwatch(color: androidx.compose.ui.graphics.Color, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(
                    color = color,
                    shape = RoundedCornerShape(10.dp),
                ),
        )
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

// -------------------------------------------------------------- providers

private data class ProviderOption(val titleRes: Int, val key: String, val custom: Boolean = false)

private val providerOptions = listOf(
    ProviderOption(R.string.key_anthropic, VaultKeys.ANTHROPIC_API_KEY),
    ProviderOption(R.string.key_deepseek, VaultKeys.DEEPSEEK_API_KEY),
    ProviderOption(R.string.key_openai, VaultKeys.OPENAI_API_KEY),
    ProviderOption(R.string.key_openrouter, VaultKeys.OPENROUTER_API_KEY),
    ProviderOption(R.string.key_gemini, VaultKeys.GEMINI_API_KEY),
    ProviderOption(R.string.key_github, VaultKeys.GITHUB_API_KEY),
)

/**
 * P0-6 Account Logins row: browser / device-code sign-in next to its
 * paired API-key action (the GitHub row shows BOTH controls in ONE row —
 * never split across sections). [keyOption] null = engine account with
 * no API-key twin (OpenCode).
 */
private data class AccountRow(
    val titleRes: Int,
    val loginId: String,
    val keyOption: ProviderOption?,
)

private val accountRows = listOf(
    AccountRow(
        R.string.account_claude,
        "anthropic",
        providerOptions.first { it.key == VaultKeys.ANTHROPIC_API_KEY },
    ),
    AccountRow(R.string.account_opencode, "opencode", keyOption = null),
    AccountRow(
        R.string.account_google,
        "gemini",
        providerOptions.first { it.key == VaultKeys.GEMINI_API_KEY },
    ),
    AccountRow(
        R.string.account_github,
        "github",
        providerOptions.first { it.key == VaultKeys.GITHUB_API_KEY },
    ),
    AccountRow(
        R.string.account_openai,
        "openai",
        providerOptions.first { it.key == VaultKeys.OPENAI_API_KEY },
    ),
)

private val customProviderOption = ProviderOption(
    titleRes = R.string.key_custom_title,
    key = VaultKeys.CUSTOM_OPENAI_API_KEY,
    custom = true,
)

@Composable
private fun ProvidersContent(
    settings: ai.kubedroid.core.data.UserSettings,
    repository: SettingsRepository,
    scope: kotlinx.coroutines.CoroutineScope,
    // P1.6-b4: rows open a dedicated per-provider auth page.
    onOpenProvider: (String) -> Unit,
) {
    val context = LocalContext.current
    val vault = remember { VaultStore(context).vault }
    var editing by remember { mutableStateOf<ProviderOption?>(null) }

    // P1.6 device (video_2.mp4): the Gemini row flipped Configured →
    // Not set the millisecond its dialog closed — the badge map had two
    // racing writers. ONE StateFlow, single writer, every emission a
    // fresh vault read (ProviderBadgeState) — a close after a landed
    // save can only re-read reality, so the badge never reverts.
    val badgeOptions = remember {
        (providerOptions + customProviderOption).map {
            ProviderBadgeOption(it.key, it.custom)
        }
    }
    val badges = remember(vault) { ProviderBadgeState(vault, badgeOptions) }
    LaunchedEffect(badges) { badges.start(this) }
    val configured by badges.configured.collectAsStateWithLifecycle()

    // ---- P0-6 section 1: No-Login Free Mode (ON by default) ----
    SectionHeader(stringResource(R.string.section_free_mode))
    ToggleRow(
        title = stringResource(R.string.free_mode_title),
        description = stringResource(R.string.free_mode_desc),
        checked = settings.freeModeOnly,
        enabled = true,
        onCheckedChange = { value ->
            scope.launch { repository.setFreeModeOnly(value) }
        },
    )

    // Phase C1: Auto-Fallback Order — on 429/quota, switch to the first
    // ordered candidate and continue the conversation automatically.
    var autoFallback by remember {
        mutableStateOf(ai.kubedroid.core.data.FallbackStore(context).enabled)
    }
    ToggleRow(
        title = stringResource(R.string.fallback_auto_title),
        description = stringResource(R.string.fallback_auto_desc),
        checked = autoFallback,
        enabled = true,
        onCheckedChange = { value ->
            autoFallback = value
            ai.kubedroid.core.data.FallbackStore(context).enabled = value
        },
    )

    // ---- P0-6 section 2: Account Logins (browser / device-code) ----
    val inspectorVm: InspectorViewModel = viewModel()
    val login by inspectorVm.login.collectAsStateWithLifecycle()
    var accountConnected by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    LaunchedEffect(vault, login) {
        // P1.4: the badge must be REAL — credential files in the
        // container (or the GitHub vault token), not "a profile exists".
        inspectorVm.refreshAccountStatus()
    }
    LaunchedEffect(inspectorVm) {
        inspectorVm.verified.collect { states -> accountConnected = states }
    }
    SectionHeader(stringResource(R.string.section_account_logins))
    accountRows.forEach { row ->
        // P1.6-b4: the whole row is ONE big tap target that opens the
        // provider's dedicated auth page (full-size actions there) —
        // the cramped dual-button row from video_1.mp4 00:10 is gone.
        AccountLoginRow(
            row = row,
            connected = accountConnected[row.loginId] == true,
            onClick = { onOpenProvider(row.loginId) },
        )
    }

    // ---- P0-6 section 3: API Keys (named multi-profile rows) ----
    SectionHeader(stringResource(R.string.section_api_keys))

    (providerOptions + customProviderOption).forEach { option ->
        val isConfigured = configured[option.key] == true
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { editing = option }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(option.titleRes),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isConfigured) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Text(
                        text = stringResource(
                            if (isConfigured) R.string.badge_configured
                            else R.string.badge_not_set,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isConfigured) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    painter = painterResource(DesignR.drawable.chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }

    editing?.let { option ->
        ProviderKeyDialog(
            option = option,
            vault = vault,
            onDone = { saved ->
                // P2 (video_1.mp4 00:28–00:38): CANCEL must not touch the
                // badge at all — no vault re-read, so no window for a
                // transient keychain miss to flip Configured → Not set.
                // Only a real SAVE re-reads the vault to confirm truth.
                if (saved) {
                    scope.launch { badges.refresh() }
                }
                editing = null
            },
        )
    }
}

/**
 * P1.6-b4: ONE whole-row tap target (≥64dp, ripple feedback) that opens
 * the provider's dedicated auth page — the cramped dual-button row
 * (video_1.mp4 00:10–00:15 dead taps) is gone. The page carries a
 * full-width ≥48dp Sign in and API key plus the live login flow.
 */
@Composable
private fun AccountLoginRow(
    row: AccountRow,
    connected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(row.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                Text(
                    text = stringResource(R.string.account_oauth_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (connected) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.account_connected),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                painter = painterResource(DesignR.drawable.chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * P1.6-b4: dedicated per-provider auth page (video_1.mp4 00:10–00:15 —
 * taps "did nothing"). Phase 3.2 grows it with CLI status/update and
 * multi-profile management; the 1.6 contract is: full-width ≥48dp
 * actions with immediate feedback, the live login flow for THIS
 * provider only, and a visible Connected/Not-signed-in status.
 */
@Composable
private fun ProviderAuthContent(
    providerId: String,
    inspectorVm: InspectorViewModel,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val context = LocalContext.current
    val vault = remember { VaultStore(context).vault }
    val row = accountRows.firstOrNull { it.loginId == providerId } ?: return
    val saveName = stringResource(row.titleRes)
    val login by inspectorVm.login.collectAsStateWithLifecycle()
    var connected by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<ProviderOption?>(null) }
    val profileStore = remember { ai.kubedroid.core.data.AuthProfileStore(context, vault) }

    LaunchedEffect(vault, login) {
        inspectorVm.refreshAccountStatus()
    }
    LaunchedEffect(inspectorVm) {
        inspectorVm.verified.collect { states ->
            connected = states[providerId] == true
        }
    }

    // Status card — connected state at a glance (the row badge lives on).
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
                    text = stringResource(row.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                Text(
                    text = stringResource(
                        if (connected) R.string.account_status_signed_in
                        else R.string.account_status_none,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (connected) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.account_connected),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }

    // Sign in — full-width, ≥48dp. P1.6 device: the tap must ALWAYS
    // produce a visible LoginFlowPanel — set the local pending flag
    // FIRST (instant panel below), then start the flow; any throw or
    // flow that never lands becomes an exact error, never a dead tap.
    var signInPending by remember { mutableStateOf(false) }
    Button(
        onClick = {
            signInPending = true
            runCatching {
                // P1.5-b5: a null script must never be a silent dead tap.
                val script = loginScript(providerId)
                if (script != null) {
                    inspectorVm.startProviderLogin(providerId, script)
                } else {
                    inspectorVm.showLoginError(
                        providerId,
                        "no sign-in flow for this provider in this build",
                    )
                }
            }.onFailure { error ->
                inspectorVm.showLoginError(
                    providerId,
                    error.message ?: error::class.java.simpleName,
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        Text(stringResource(R.string.account_sign_in))
    }

    // API key — full-width, ≥48dp (paired key only; OpenCode has none).
    row.keyOption?.let { option ->
        OutlinedButton(
            onClick = { editingKey = option },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.account_api_key))
        }
    }

    val rowLogin = login
    val realPanel = rowLogin != null && rowLogin.provider == providerId
    LaunchedEffect(realPanel) {
        if (realPanel) signInPending = false
    }
    // Watchdog: if the VM state never lands (busy executor, dropped
    // dispatch), surface the exact reason instead of a silent click.
    LaunchedEffect(signInPending, providerId) {
        if (signInPending && !realPanel) {
            val landed = withTimeoutOrNull(4_000L) {
                inspectorVm.login.first { it?.provider == providerId }
            }
            if (landed == null) {
                inspectorVm.showLoginError(
                    providerId,
                    "sign-in did not start (sandbox busy?) — tap Sign in again",
                )
            }
        }
    }
    if (realPanel && rowLogin != null) {
        LoginFlowPanel(
            loginState = rowLogin,
            onSaveAccount = {
                scope.launch {
                    profileStore.saveAccount(
                        row.keyOption?.key ?: providerId,
                        saveName,
                    )
                    inspectorVm.dismissLogin()
                }
            },
            onInstallCli = { inspectorVm.installCli(providerId) },
            onDismiss = { inspectorVm.dismissLogin() },
            onSubmitCode = inspectorVm::submitLoginCode,
            onSignOut = { inspectorVm.signOutProvider(providerId) },
            modifier = Modifier.padding(top = 6.dp),
        )
    } else if (signInPending) {
        // IMMEDIATE visible panel while the VM state lands — the tap is
        // never a no-op (device: silent Sign in on PROVIDER_AUTH).
        LoginFlowPanel(
            loginState = ai.kubedroid.feature.settings.ProviderLoginState(providerId),
            onSaveAccount = {},
            onDismiss = { signInPending = false },
            onSubmitCode = {},
            onSignOut = {},
            onInstallCli = null,
            modifier = Modifier.padding(top = 6.dp),
        )
        androidx.compose.material3.LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        )
    }

    editingKey?.let { option ->
        ProviderKeyDialog(
            option = option,
            vault = vault,
            onDone = { editingKey = null },
        )
    }
}

/**
 * Shared WAITING/OK/FAILED panel for one running account login (C1c
 * dialog + P0-6 account rows): streams the browser URL, the device
 * code, and the save/dismiss actions.
 */
@Composable
private fun LoginFlowPanel(
    loginState: ai.kubedroid.feature.settings.ProviderLoginState,
    onSaveAccount: () -> Unit,
    onDismiss: () -> Unit,
    /** P1.4: Paste-authorization-code Submit → live child stdin (FIFO). */
    onSubmitCode: (String) -> Unit,
    /** P1.4: working Sign Out — removes the credential this flow created. */
    onSignOut: () -> Unit,
    /** P1.5-b5: one-tap CLI install when sign-in failed because the CLI is missing. */
    onInstallCli: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var pasteCode by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf("")
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp)) {
            when (loginState.status) {
                LoginStatus.WAITING -> {
                    Text(
                        text = stringResource(R.string.login_waiting),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    loginState.url?.let { url ->
                        Text(
                            text = url,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Row {
                            TextButton(onClick = {
                                clipboard.setText(
                                    androidx.compose.ui.text.AnnotatedString(url),
                                )
                            }) { Text(stringResource(R.string.login_copy)) }
                            TextButton(onClick = {
                                val intent = android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(url),
                                )
                                runCatching { context.startActivity(intent) }
                            }) { Text(stringResource(R.string.login_open)) }
                        }
                    }
                    loginState.code?.let { code ->
                        Text(
                            text = stringResource(R.string.login_code, code),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    // P1.4: real paste-back channel — the code goes to the
                    // CLI's stdin (FIFO), not just into the clipboard.
                    androidx.compose.material3.OutlinedTextField(
                        value = pasteCode,
                        onValueChange = { pasteCode = it },
                        label = {
                            Text(stringResource(R.string.login_paste_code))
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                    )
                    Row {
                        TextButton(
                            onClick = {
                                onSubmitCode(pasteCode)
                                pasteCode = ""
                            },
                            enabled = pasteCode.isNotBlank(),
                        ) { Text(stringResource(R.string.login_submit)) }
                        loginState.detail?.let { detail ->
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp, top = 12.dp),
                            )
                        }
                    }
                }
                LoginStatus.OK -> {
                    Text(
                        text = stringResource(R.string.login_ok),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row {
                        TextButton(onClick = onSaveAccount) {
                            Text(stringResource(R.string.login_save_account))
                        }
                        TextButton(onClick = onSignOut) {
                            Text(stringResource(R.string.login_sign_out))
                        }
                    }
                }
                LoginStatus.FAILED -> {
                    Text(
                        text = stringResource(
                            R.string.login_failed,
                            loginState.detail ?: "",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row {
                        // P1.5-b5: device `DETAIL=agy (Antigravity CLI) is
                        // not installed LOGIN_FAIL` — a dead end with no
                        // way forward. Offer the real 1-tap install.
                        val cliMissing = listOf("not installed", "could not be installed")
                            .any { marker -> loginState.detail?.contains(marker) == true }
                        if (cliMissing && onInstallCli != null) {
                            TextButton(onClick = onInstallCli) {
                                Text(stringResource(R.string.login_install_cli))
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.inspector_cancel))
                        }
                        TextButton(onClick = onSignOut) {
                            Text(stringResource(R.string.login_sign_out))
                        }
                    }
                }
            }
        }
    }
}

/** One-provider bottom-of-screen dialog: paste / save / clear. */
@Composable
private fun ProviderKeyDialog(
    option: ProviderOption,
    vault: ai.kubedroid.core.data.SecretVault,
    onDone: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val profileStore = remember(option) {
        ai.kubedroid.core.data.AuthProfileStore(context, vault)
    }
    var input by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var profileName by remember { mutableStateOf("") }
    var profiles by remember { mutableStateOf(profileStore.list(option.key)) }
    val inspectorVm: InspectorViewModel = viewModel()
    val login by inspectorVm.login.collectAsStateWithLifecycle()
    val providerScript = remember(option.key) { loginScript(option.key) }
    // Hoisted out of onClick lambdas: stringResource is composable-context
    // only (the login panel owns its own clipboard access).
    val accountName = stringResource(R.string.login_account_name)
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text(stringResource(option.titleRes)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                // ---- Phase C1: named profiles for this provider ----
                if (profiles.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.profiles_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 180.dp)) {
                    items(profiles, key = { it.id }) { profile ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = profile.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                )
                                Text(
                                    text = stringResource(
                                        if (profile.kind == ai.kubedroid.core.data.AuthProfileKind.ACCOUNT) {
                                            R.string.profiles_kind_account
                                        } else {
                                            R.string.profiles_kind_key
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    profileStore.activate(profile)
                                    profiles = profileStore.list(option.key)
                                }
                            }) {
                                Text(
                                    text = stringResource(
                                        if (profileStore.activeId(option.key) == profile.id) {
                                            R.string.profiles_active
                                        } else {
                                            R.string.profiles_use
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    profileStore.remove(profile.id)
                                    profiles = profileStore.list(option.key)
                                }
                            }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    painter = painterResource(ai.kubedroid.core.design.R.drawable.x),
                                    contentDescription = stringResource(R.string.inspector_cancel),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    }
                }
                if (option.custom) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.key_custom_base_hint)) },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    placeholder = {
                        Text(
                            text = stringResource(
                                if (option.custom) R.string.key_api_hint
                                else R.string.key_clear_hint,
                            ),
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.profile_name_hint)) },
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth(),
                )

                // ---- Phase C1: browser / device-code account login ----
                if (providerScript != null) {
                    TextButton(
                        onClick = {
                            inspectorVm.startProviderLogin(option.key, providerScript)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.login_sign_in))
                    }
                }
                val loginState = login
                if (loginState != null && loginState.provider == option.key) {
                    LoginFlowPanel(
                        loginState = loginState,
                        onSaveAccount = {
                            scope.launch {
                                profileStore.saveAccount(option.key, accountName)
                                profiles = profileStore.list(option.key)
                                inspectorVm.dismissLogin()
                            }
                        },
                        onDismiss = { inspectorVm.dismissLogin() },
                        onSubmitCode = inspectorVm::submitLoginCode,
                        onSignOut = { inspectorVm.signOutProvider(option.key) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    scope.launch {
                        val named = profileName.isNotBlank()
                        if (named && input.isNotBlank()) {
                            // Phase C1: named multi-profile slot (secret in
                            // the vault, activated into the canonical key).
                            profileStore.saveApiKey(
                                provider = option.key,
                                name = profileName.trim(),
                                key = input.trim(),
                                baseUrl = if (option.custom && baseUrl.isNotBlank()) {
                                    baseUrl.trim()
                                } else {
                                    null
                                },
                            )
                        } else if (option.custom) {
                            if (baseUrl.isBlank()) {
                                vault.delete(VaultKeys.CUSTOM_OPENAI_BASE_URL)
                                vault.delete(VaultKeys.CUSTOM_OPENAI_API_KEY)
                            } else {
                                vault.set(VaultKeys.CUSTOM_OPENAI_BASE_URL, baseUrl.trim())
                                if (input.isNotBlank()) {
                                    vault.set(VaultKeys.CUSTOM_OPENAI_API_KEY, input.trim())
                                }
                            }
                        } else if (input.isBlank()) {
                            vault.delete(option.key)
                        } else {
                            vault.set(option.key, input.trim())
                        }
                        // P1.3: a key only unlocks its provider's models
                        // if the RUNNING opencode serve is restarted with
                        // the new env — tell WorkspaceViewModel now.
                        ai.kubedroid.core.data.ProviderKeyEvents.keysChanged()
                        onDone(true)
                    }
                },
            ) {
                Text(stringResource(R.string.key_save))
            }
        },
        dismissButton = {
            TextButton(onClick = { onDone(false) }) {
                Text(stringResource(R.string.inspector_cancel))
            }
        },
    )
}

// ------------------------------------------------------------- extensions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtensionsContent(vm: InspectorViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(InspectorTab.MCP) }
    LaunchedEffect(tab) { vm.selectTab(tab) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = tab == InspectorTab.MCP,
            onClick = { tab = InspectorTab.MCP },
            label = { Text(stringResource(R.string.inspector_tab_mcp)) },
        )
        FilterChip(
            selected = tab == InspectorTab.SKILLS,
            onClick = { tab = InspectorTab.SKILLS },
            label = { Text(stringResource(R.string.inspector_tab_skills)) },
        )
    }
    InspectorActionMessages(vm)
    when (tab) {
        InspectorTab.MCP -> McpTab(state, vm)
        InspectorTab.SKILLS -> SkillsTab(state, vm)
        InspectorTab.STORAGE -> Unit
    }
    InspectorConfigDialog(vm)
}

// ---------------------------------------------------------------- sandbox

@Composable
private fun SandboxContent(vm: InspectorViewModel, onSandboxReset: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var snapshotConfirm by remember { mutableStateOf(false) }
    var resetConfirm by remember { mutableStateOf(false) }
    InspectorActionMessages(vm)
    StorageTab(
        state = state,
        vm = vm,
        onSnapshot = { snapshotConfirm = true },
        onReset = { resetConfirm = true },
    )
    InspectorSnapshotResetDialogs(
        vm = vm,
        snapshotConfirm = snapshotConfirm,
        resetConfirm = resetConfirm,
        onDismissSnapshot = { snapshotConfirm = false },
        onDismissReset = { resetConfirm = false },
        onResetDone = onSandboxReset,
    )
}

// ------------------------------------------------------------------- apks

@Composable
private fun ApksContent(vm: InspectorViewModel, onPreviewApk: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    InspectorActionMessages(vm)
    ApksTab(state = state, vm = vm, onPreviewApk = onPreviewApk)
}

// ------------------------------------------------------------------ about

@Composable
private fun AboutContent(
    context: android.content.Context,
    onOpenPreflight: () -> Unit,
    onOpenLicenses: () -> Unit,
) {
    val packageInfo = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    val isDebug = remember(context) {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    InfoRow(
        label = stringResource(R.string.label_version),
        value = "${packageInfo.versionName} " +
            "(${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(packageInfo)})",
    )
    InfoRow(
        label = stringResource(R.string.label_build),
        value = stringResource(if (isDebug) R.string.build_debug else R.string.build_release),
    )

    SectionHeader(stringResource(R.string.crash_log_title))
    val crashLog = remember { CrashLog.read(context) }
    val clipboard = LocalClipboardManager.current
    var expanded by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            if (crashLog == null) {
                Text(
                    text = stringResource(R.string.crash_log_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = crashLog,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) 200 else 8,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(crashLog))
                            Toast.makeText(
                                context,
                                context.getString(R.string.crash_log_copied),
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.crash_log_copy),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(
                            text = stringResource(
                                if (expanded) R.string.crash_log_less
                                else R.string.crash_log_more,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }

    SettingsNavRow(
        icon = DesignR.drawable.shield_check,
        title = stringResource(R.string.preflight_shortcut),
        subtitle = stringResource(R.string.preflight_shortcut_sub),
        onClick = onOpenPreflight,
    )
    SettingsNavRow(
        icon = DesignR.drawable.info,
        title = stringResource(R.string.label_licenses),
        subtitle = stringResource(R.string.licenses_title),
        onClick = onOpenLicenses,
    )
}

// ---------------------------------------------------------------- helpers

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
