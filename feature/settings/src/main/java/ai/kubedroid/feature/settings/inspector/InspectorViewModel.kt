package ai.kubedroid.feature.settings.inspector

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.mcpserver.McpProbe
import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.DiskUsage
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxPaths
import ai.kubedroid.core.sandbox.SandboxRuntime
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class InspectorTab { MCP, SKILLS, STORAGE }

sealed interface ProbeUi {
    data object Idle : ProbeUi
    data object Loading : ProbeUi
    data class Working(val tools: List<String>, val latencyMs: Long, val serverInfo: String?) : ProbeUi
    data class Broken(val error: String) : ProbeUi
}

data class McpRowState(
    val entry: McpServerEntry,
    val probe: ProbeUi = ProbeUi.Idle,
    val expanded: Boolean = false,
)

data class SkillRow(
    val name: String,
    val description: String?,
    val version: String?,
    val malformed: Boolean,
    val error: String?,
    val brokenLink: Boolean,
    val markdown: String?,
    val path: String,
    /** Origin shown as a viewer chip: frontmatter `source` or the skill dir. */
    val source: String? = null,
)

data class ToolInventory(
    val apt: List<String>,
    val npm: List<String>,
    val pip: List<String>,
)

data class StorageItem(val label: String, val bytes: Long)

/** One sandboxed APK shown under Inspector → Tools & Storage. */
data class SandboxApk(
    val packageName: String,
    val versionName: String?,
    val label: String,
)

data class InspectorUiState(
    val tab: InspectorTab = InspectorTab.MCP,
    val bootstrapped: Boolean = false,
    val mcpRows: List<McpRowState> = emptyList(),
    val mcpScanning: Boolean = false,
    val mcpScanError: String? = null,
    val configText: Pair<McpSource, String>? = null,
    val skills: List<SkillRow> = emptyList(),
    val skillsLoading: Boolean = false,
    val skillsError: String? = null,
    val inventory: ToolInventory? = null,
    val inventoryLoading: Boolean = false,
    val inventoryError: String? = null,
    val storage: List<StorageItem> = emptyList(),
    val storageLoading: Boolean = false,
    val apks: List<SandboxApk> = emptyList(),
    val apksLoading: Boolean = false,
    val apksError: String? = null,
    val actionBusy: Boolean = false,
    val actionMessage: String? = null,
    val actionError: String? = null,
)

/**
 * Backing state for the Live AI Ecosystem Inspector. Every read is a real
 * container exec or an Android-side file walk — nothing is curated or
 * cached across boots. Probes are non-destructive JSON-RPC calls.
 */
class InspectorViewModel(
    private val appContext: Context,
) : ViewModel() {

    /** P1.4: vault access for token persistence + sign-out. */
    private val vault: ai.kubedroid.core.data.SecretVault by lazy {
        ai.kubedroid.core.data.VaultStore(appContext).vault
    }


    private val _state = MutableStateFlow(InspectorUiState())
    val state: StateFlow<InspectorUiState> = _state.asStateFlow()

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    init {
        refreshMcp()
        refreshSkills()
        refreshTools()
        refreshStorage()
        refreshApks()
    }

    // ------------------------------------------------------- shared helpers

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\"'\"'") + "'"

    /** Escapes a string for embedding inside a jq program. */
    private fun jqString(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun stdioCommand(t: McpTransport.Stdio): String {
        val keyPattern = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
        val exports = t.env.entries.filter { (k, _) -> keyPattern.matches(k) }
            .joinToString("") { (k, v) -> "export $k=${shellQuote(v)}; " }
        val argv = (listOf(t.command) + t.args).joinToString(" ") { shellQuote(it) }
        return exports + argv
    }

    private suspend fun exec(
        engine: EngineChoice,
        script: String,
        timeoutMs: Long = 20_000,
    ): String {
        val paths = SandboxPaths.from(appContext)
        val runner = ContainerRunner(paths)
        val result = runner.sh(engine, script, timeoutMs)
        if (!result.succeeded) {
            error("command failed (exit ${result.exitCode}): ${result.output.take(400)}")
        }
        return result.output
    }

    private fun fail(message: String) {
        _state.update { it.copy(actionBusy = false, actionError = message) }
    }

    // -------------------------------------------------- account login (C1)
    private val _login = MutableStateFlow<ai.kubedroid.feature.settings.ProviderLoginState?>(null)
    val login: StateFlow<ai.kubedroid.feature.settings.ProviderLoginState?> =
        _login.asStateFlow()

    private var loginJob: kotlinx.coroutines.Job? = null

    /**
     * P1.5-b5: monotonically increasing token — when a tap cancels the
     * running job, the superseded job must stop writing to the panel
     * (its runCatching would otherwise catch the CancellationException
     * and overwrite the fresh state).
     */
    @kotlin.jvm.Volatile
    private var loginGeneration: Int = 0

    /**
     * Streams an engine browser/device login inside the sandbox: URL and
     * code lines update the UI live while the CLI polls `auth status`.
     * The provider's [script] comes from `loginScript(provider)`.
     */
    fun startProviderLogin(provider: String, script: String) {
        // P1.5-b5: NEVER silently ignore a tap — a running poll (up to
        // 6 min) used to swallow every subsequent Sign in, and the
        // engine==null path wrote only `actionError`, which Settings
        // never displays. Cancel-and-replace; pre-flight failures land
        // ON the login panel.
        val generation = loginGeneration + 1
        loginGeneration = generation
        loginJob?.cancel()
        val engine = SandboxRuntime.state.value.engine
        if (engine == null) {
            showLoginError(provider, "sandbox not running — boot it before signing in")
            return
        }
        _login.value = ai.kubedroid.feature.settings.ProviderLoginState(provider)
        loginJob = viewModelScope.launch {
            val paths = SandboxPaths.from(appContext)
            val runner = ContainerRunner(paths)
            val result = runCatching {
                runner.sh(engine, script, 6 * 60_000, onLine = { line ->
                    if (generation != loginGeneration) return@sh
                    val update = ai.kubedroid.feature.settings.parseLoginLine(line) ?: return@sh
                    // P1.4: the GitHub device flow's ACCESS token goes
                    // straight into the vault — it used to be parsed and
                    // thrown away, so `gh`/env never saw the login.
                    update.token?.let { token ->
                        // onLine is NOT a coroutine body — vault.set is
                        // suspend, so persist on the VM scope.
                        viewModelScope.launch {
                            runCatching {
                                vault.set(
                                    ai.kubedroid.core.data.VaultKeys.GITHUB_API_KEY,
                                    token,
                                )
                            }
                            ai.kubedroid.core.data.ProviderKeyEvents.keysChanged()
                        }
                    }
                    _login.update { current ->
                        val base = current ?: return@update null
                        base.copy(
                            url = update.url ?: base.url,
                            code = update.code ?: base.code,
                            detail = update.detail ?: base.detail,
                            status = when (update.ok) {
                                true -> ai.kubedroid.feature.settings.LoginStatus.OK
                                false -> ai.kubedroid.feature.settings.LoginStatus.FAILED
                                null -> base.status
                            },
                        )
                    }
                })
            }.getOrElse { error ->
                if (generation == loginGeneration) {
                    _login.value = ai.kubedroid.feature.settings.ProviderLoginState(
                        provider = provider,
                        status = ai.kubedroid.feature.settings.LoginStatus.FAILED,
                        detail = error.message ?: error::class.java.simpleName,
                    )
                }
                return@launch
            }
            val ok = result.succeeded ||
                result.output.lineSequence().any { it.trim() == "LOGIN_OK" }
            if (generation == loginGeneration) {
                _login.value = ai.kubedroid.feature.settings.ProviderLoginState(
                    provider = provider,
                    url = _login.value?.url,
                    code = _login.value?.code,
                    status = if (ok) {
                        ai.kubedroid.feature.settings.LoginStatus.OK
                    } else {
                        ai.kubedroid.feature.settings.LoginStatus.FAILED
                    },
                    detail = if (ok) null else result.diagnostics().take(400),
                )
            }
        }
    }

    fun dismissLogin() {
        _login.value = null
    }

    /**
     * P1.5-b5: surface a pre-flight failure ON the login panel — the old
     * [fail] only wrote `actionError`, which Settings never displays
     * (device: `OpenCode Account → Sign in` looked like a dead tap).
     */
    fun showLoginError(provider: String, detail: String) {
        _login.value = ai.kubedroid.feature.settings.ProviderLoginState(
            provider = provider,
            status = ai.kubedroid.feature.settings.LoginStatus.FAILED,
            detail = detail,
        )
    }

    /**
     * P1.5-b5: 1-tap CLI install for account logins whose CLI is missing
     * in the sandbox (device: `DETAIL=agy (Antigravity CLI) is not
     * installed LOGIN_FAIL`). Streams `DETAIL=` progress into the panel,
     * then — on success — hands straight off to the provider's OAuth
     * [loginScript].
     */
    fun installCli(provider: String) {
        val script = ai.kubedroid.feature.settings.cliInstallScript(provider)
        if (script == null) {
            showLoginError(provider, "no installer for this provider in this build")
            return
        }
        val engine = SandboxRuntime.state.value.engine
        if (engine == null) {
            showLoginError(provider, "sandbox not running — boot it before installing the CLI")
            return
        }
        val generation = loginGeneration + 1
        loginGeneration = generation
        loginJob?.cancel()
        _login.value = ai.kubedroid.feature.settings.ProviderLoginState(provider)
        loginJob = viewModelScope.launch {
            val paths = SandboxPaths.from(appContext)
            val runner = ContainerRunner(paths)
            val result = runCatching {
                runner.sh(engine, script, 10 * 60_000, onLine = { line ->
                    if (generation != loginGeneration) return@sh
                    val update = ai.kubedroid.feature.settings.parseLoginLine(line) ?: return@sh
                    _login.update { current ->
                        val base = current ?: return@update null
                        base.copy(
                            detail = update.detail ?: base.detail,
                            status = when (update.ok) {
                                true -> ai.kubedroid.feature.settings.LoginStatus.OK
                                false -> ai.kubedroid.feature.settings.LoginStatus.FAILED
                                null -> base.status
                            },
                        )
                    }
                })
            }.getOrElse { error ->
                if (generation == loginGeneration) {
                    _login.value = ai.kubedroid.feature.settings.ProviderLoginState(
                        provider = provider,
                        status = ai.kubedroid.feature.settings.LoginStatus.FAILED,
                        detail = error.message ?: error::class.java.simpleName,
                    )
                }
                return@launch
            }
            if (generation != loginGeneration) return@launch
            val oauth = ai.kubedroid.feature.settings.loginScript(provider)
            if (result.succeeded && oauth != null) {
                // CLI is in — start the real OAuth flow immediately.
                startProviderLogin(provider, oauth)
            } else {
                _login.value = ai.kubedroid.feature.settings.ProviderLoginState(
                    provider = provider,
                    status = ai.kubedroid.feature.settings.LoginStatus.FAILED,
                    detail = _login.value?.detail ?: result.diagnostics().take(400),
                )
            }
        }
    }

    /**
     * P1.4: REAL connected state — credential files inside the container
     * (plus the GitHub vault token), never "a profile exists" and never
     * `auth list`'s exit 0 (which passes with zero accounts).
     */
    private val _verified = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val verified: StateFlow<Map<String, Boolean>> = _verified.asStateFlow()
    private var verifyJob: kotlinx.coroutines.Job? = null

    fun refreshAccountStatus() {
        if (verifyJob?.isActive == true) return
        verifyJob = viewModelScope.launch {
            val states = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
            states["github"] = runCatching {
                vault.get(ai.kubedroid.core.data.VaultKeys.GITHUB_API_KEY)?.isNotBlank() == true
            }.getOrDefault(false)
            val engine = SandboxRuntime.state.value.engine
            if (engine != null) {
                runCatching {
                    val paths = SandboxPaths.from(appContext)
                    val runner = ContainerRunner(paths)
                    runner.sh(
                        engine = engine,
                        script = ai.kubedroid.feature.settings.accountVerifyScript(),
                        timeoutMs = 20_000,
                        onLine = { line ->
                            val id = line.trim().substringAfter("VERIFIED=", "")
                            if (id.isNotEmpty() && id != line.trim() && id != "_DONE") {
                                states[id] = true
                            }
                        },
                    )
                }
            }
            _verified.value = states.toMap()
        }
    }

    /**
     * P1.4: the card's Paste-authorization-code Submit — writes `CODE\n`
     * to the login FIFO the live child (`agy login --no-browser`) reads
     * as stdin. The code must pass the strict [deviceCode] grammar first
     * ("Paste" never reaches the CLI).
     */
    fun submitLoginCode(code: String) {
        val engine = SandboxRuntime.state.value.engine
        if (engine == null) {
            fail("sandbox not running — boot it before submitting a code")
            return
        }
        val clean = ai.kubedroid.feature.settings.deviceCode(code)
        if (clean == null) {
            _login.update {
                it?.copy(
                    status = ai.kubedroid.feature.settings.LoginStatus.FAILED,
                    detail = "not an authorization code (expected ABCD-1234 style)",
                )
            }
            return
        }
        viewModelScope.launch {
            val paths = SandboxPaths.from(appContext)
            val runner = ContainerRunner(paths)
            val result = runCatching {
                runner.sh(
                    engine = engine,
                    script = "printf '%s\\n' '$clean' > /tmp/kd_login_in",
                    timeoutMs = 10_000,
                )
            }.getOrElse { error ->
                _login.update {
                    it?.copy(
                        status = ai.kubedroid.feature.settings.LoginStatus.FAILED,
                        detail = "could not send code: " +
                            (error.message ?: error::class.java.simpleName),
                    )
                }
                return@launch
            }
            _login.update { current ->
                current?.copy(
                    // Not a terminal status — the script's own poll is.
                    detail = if (result.succeeded) {
                        "code sent — finish the sign-in in the browser"
                    } else {
                        result.diagnostics().take(400)
                    },
                )
            }
        }
    }

    /**
     * P1.4: working Sign Out — removes exactly what the login created
     * (credential file in the container + host vault key for GitHub)
     * and emits a key event so a running opencode serve restarts without
     * the stale credential.
     */
    fun signOutProvider(provider: String) {
        val engine = SandboxRuntime.state.value.engine
        if (engine == null) {
            fail("sandbox not running — boot it before signing out")
            return
        }
        val script = ai.kubedroid.feature.settings.signOutScript(provider)
        val isGithub = ai.kubedroid.feature.settings.loginProviderId(provider) == "github"
        viewModelScope.launch {
            val paths = SandboxPaths.from(appContext)
            val runner = ContainerRunner(paths)
            val error = if (script == null) {
                null
            } else {
                runCatching { runner.sh(engine, script, 20_000) }
                    .exceptionOrNull()
                    ?.message
            }
            if (isGithub) runCatching { vault.delete(ai.kubedroid.core.data.VaultKeys.GITHUB_API_KEY) }
            runCatching { ai.kubedroid.core.data.ProviderKeyEvents.keysChanged() }
            _login.value = if (error == null) {
                null
            } else {
                ai.kubedroid.feature.settings.ProviderLoginState(
                    provider = provider,
                    status = ai.kubedroid.feature.settings.LoginStatus.FAILED,
                    detail = "sign-out failed: $error",
                )
            }
        }
    }


    private fun configPath(source: McpSource): String = when (source) {
        McpSource.OPENCODE -> "/root/.config/opencode/opencode.json"
        McpSource.CLAUDE -> "/root/.claude/.mcp.json"
    }

    // ------------------------------------------------------------- tab logic

    fun selectTab(tab: InspectorTab) {
        _state.update { it.copy(tab = tab) }
        when (tab) {
            InspectorTab.MCP -> if (_state.value.mcpRows.isEmpty()) refreshMcp()
            InspectorTab.SKILLS -> if (_state.value.skills.isEmpty()) refreshSkills()
            InspectorTab.STORAGE -> if (_state.value.storage.isEmpty()) {
                refreshTools()
                refreshStorage()
            }
        }
    }

    // -------------------------------------------------------------- MCP tab

    fun refreshMcp() {
        val engine = SandboxRuntime.state.value.engine
        if (engine == null) {
            _state.update { it.copy(bootstrapped = false, mcpRows = emptyList(), mcpScanError = null) }
            return
        }
        _state.update { it.copy(bootstrapped = true, mcpScanning = true, mcpScanError = null) }
        viewModelScope.launch {
            try {
                val entries = scanConfigs(engine)
                _state.update {
                    it.copy(mcpScanning = false, mcpRows = entries.map { e -> McpRowState(e) })
                }
                entries.forEach { entry -> probe(entry.name) }
            } catch (e: Exception) {
                _state.update { it.copy(mcpScanning = false, mcpScanError = e.message ?: "scan failed") }
            }
        }
    }

    /** One entry's live JSON-RPC probe (HTTP/SSE or in-sandbox stdio). */
    fun probe(name: String) {
        val engine = SandboxRuntime.state.value.engine ?: return
        val row = _state.value.mcpRows.firstOrNull { it.entry.name == name } ?: return
        _state.update { s ->
            s.copy(mcpRows = s.mcpRows.map {
                if (it.entry.name == name) it.copy(probe = ProbeUi.Loading) else it
            })
        }
        viewModelScope.launch {
            val paths = SandboxPaths.from(appContext)
            val result = try {
                when (val t = row.entry.transport) {
                    is McpTransport.Http -> McpProbe.probeHttp(
                        exec = McpProbe.containerExec(paths, engine),
                        url = t.url,
                        authHeader = t.authHeader,
                    )
                    is McpTransport.Stdio -> McpProbe.probeStdio(
                        start = McpProbe.containerStart(paths, engine),
                        command = stdioCommand(t),
                    )
                    is McpTransport.Unsupported ->
                        McpProbe.ProbeResult(ok = false, error = t.reason)
                }
            } catch (e: Exception) {
                McpProbe.ProbeResult(ok = false, error = e.message ?: e::class.java.simpleName)
            }
            _state.update { s ->
                s.copy(
                    mcpRows = s.mcpRows.map { r ->
                        if (r.entry.name != name) {
                            r
                        } else {
                            val ui = if (result.ok) {
                                ProbeUi.Working(result.tools, result.latencyMs, result.serverInfo)
                            } else {
                                ProbeUi.Broken(result.error ?: "probe failed")
                            }
                            r.copy(probe = ui)
                        }
                    },
                )
            }
        }
    }

    fun probeAll() = _state.value.mcpRows.forEach { probe(it.entry.name) }

    fun toggleExpanded(name: String) {
        _state.update { s ->
            s.copy(mcpRows = s.mcpRows.map {
                if (it.entry.name == name) it.copy(expanded = !it.expanded) else it
            })
        }
    }

    /** Raw config text for the "View Config" dialog. */
    fun viewConfig(source: McpSource) {
        val engine = SandboxRuntime.state.value.engine ?: return
        viewModelScope.launch {
            try {
                val out = exec(engine, "cat '${configPath(source)}' 2>/dev/null || echo '{}'")
                val text = runCatching { json.parseToJsonElement(out).toString() }.getOrDefault(out)
                _state.update { it.copy(configText = source to text) }
            } catch (e: Exception) {
                fail(e.message ?: "could not read config")
            }
        }
    }

    fun closeConfig() = _state.update { it.copy(configText = null) }

    /**
     * Remove one server from its config — jq `del()` + atomic rename, so
     * every other key in the file is preserved.
     */
    fun removeServer(name: String) {
        val engine = SandboxRuntime.state.value.engine ?: return
        val row = _state.value.mcpRows.firstOrNull { it.entry.name == name } ?: return
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            val file = configPath(row.entry.source)
            val key = when (row.entry.source) {
                McpSource.OPENCODE -> ".mcp"
                McpSource.CLAUDE -> ".mcpServers"
            }
            val script = "f='$file'; " +
                "[ -s \"\$f\" ] || printf '{}' > \"\$f\"; " +
                "jq -e . \"\$f\" >/dev/null 2>&1 || { echo 'config is not valid JSON'; exit 1; }; " +
                "tmp=\"\$f.tmp\"; " +
                "jq 'del(${key}[\"${jqString(name)}\"])' \"\$f\" > \"\$tmp\" && " +
                "jq -e . \"\$tmp\" >/dev/null && mv \"\$tmp\" \"\$f\""
            try {
                exec(engine, script, timeoutMs = 15_000)
                refreshMcp()
                _state.update { it.copy(actionBusy = false, actionMessage = "Removed $name") }
            } catch (e: Exception) {
                fail(e.message ?: "remove failed")
            }
        }
    }

    // ----------------------------------------------------------- Skills tab

    fun refreshSkills() {
        val engine = SandboxRuntime.state.value.engine
        if (engine == null) {
            _state.update { it.copy(bootstrapped = false, skills = emptyList()) }
            return
        }
        _state.update { it.copy(bootstrapped = true, skillsLoading = true, skillsError = null) }
        viewModelScope.launch {
            try {
                val rows = SkillsScan.parse(scanSkills(engine))
                _state.update { it.copy(skillsLoading = false, skills = rows) }
            } catch (e: Exception) {
                _state.update { it.copy(skillsLoading = false, skillsError = e.message ?: "scan failed") }
            }
        }
    }

    private suspend fun scanConfigs(engine: EngineChoice): List<McpServerEntry> {
        val ocScript = "f=/root/.config/opencode/opencode.json; " +
            "jq -c '(.mcp // {}) | with_entries(select(.value | type == \"object\"))' " +
            "\"\$f\" 2>/dev/null || echo '{}'"
        val clScript = "f=/root/.claude/.mcp.json; " +
            "jq -c '(.mcpServers // {}) | with_entries(select(.value | type == \"object\"))' " +
            "\"\$f\" 2>/dev/null || echo '{}'"
        val oc = exec(engine, ocScript)
        val cl = exec(engine, clScript)
        return McpConfigScan.parse(McpSource.OPENCODE, oc) +
            McpConfigScan.parse(McpSource.CLAUDE, cl)
    }

    private suspend fun scanSkills(engine: EngineChoice): String {
        val script = """
            for link in /root/.agents/skills /root/.config/opencode/skills /root/.claude/skills; do
              if [ -L "${'$'}link" ] && [ ! -e "${'$'}link" ]; then echo "@@BROKEN_LINK@${'$'}link"; fi
            done
            for f in /root/.sandbox-shared/skills/*/SKILL.md; do
              [ -e "${'$'}f" ] || continue
              if [ -L "${'$'}f" ] && [ ! -e "${'$'}f" ]; then echo "@@BROKEN_SKILL@${'$'}f"; continue; fi
              echo "@@FILE@${'$'}f"
              cat "${'$'}f"
              echo "@@END@"
            done
        """.trimIndent()
        return exec(engine, script, timeoutMs = 20_000)
    }

    // ------------------------------------------------------- Tools & Storage

    fun refreshTools() {
        val engine = SandboxRuntime.state.value.engine ?: return
        _state.update { it.copy(inventoryLoading = true, inventoryError = null) }
        viewModelScope.launch {
            try {
                val apt = exec(engine, "apt-mark showmanual 2>/dev/null || true", 30_000)
                val npm = exec(engine, "npm -g list --depth=0 2>/dev/null || true", 60_000)
                val pip = exec(engine, "pip list 2>/dev/null || pip3 list 2>/dev/null || true", 60_000)
                val npmNames = npm.lineSequence()
                    .mapNotNull { Regex("(?:├──|└──)\\s+(.+)").find(it)?.groupValues?.get(1)?.trim() }
                    .map { raw -> if ('@' in raw) raw.substringBeforeLast('@') else raw }
                    .toList()
                val inventory = ToolInventory(
                    apt = apt.lines().filter { it.isNotBlank() }.sorted(),
                    npm = npmNames,
                    pip = pip.lines().map { it.trim() }
                        .filter { it.isNotBlank() && !it.startsWith('-') && !it.contains("Location:") }
                        .drop(1),
                )
                _state.update { it.copy(inventoryLoading = false, inventory = inventory) }
            } catch (e: Exception) {
                _state.update { it.copy(inventoryLoading = false, inventoryError = e.message ?: "inventory failed") }
            }
        }
    }

    fun refreshStorage() {
        _state.update { it.copy(storageLoading = true) }
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val root = SandboxPaths.from(appContext).root
                if (!root.isDirectory) {
                    emptyList()
                } else {
                    (root.listFiles() ?: emptyArray())
                        // Real allocated bytes (st_blocks*512, hardlinks
                        // deduped) — File.length() showed sparse catalog
                        // files as 105 GB on device.
                        .map { child -> StorageItem(child.name, DiskUsage.allocatedBytes(child)) }
                        .filter { it.bytes > 0 }
                        .sortedByDescending { it.bytes }
                }
            }
            _state.update { it.copy(storageLoading = false, storage = items) }
        }
    }

    // --------------------------------------------------- sandboxed APKs

    fun refreshApks() {
        _state.update { it.copy(apksLoading = true, apksError = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { ApkPackageManager.installed(appContext) }
            }
            _state.update { state ->
                result.fold(
                    onSuccess = { apps ->
                        state.copy(
                            apksLoading = false,
                            // Hide BlackBox's own framework stub + the host
                            // app — only real sandboxed APKs get rows.
                            apks = apps
                                .filter { SandboxApkFilter.visible(it.packageName, appContext.packageName) }
                                .map { app ->
                                    SandboxApk(app.packageName, app.versionName, app.label)
                                },
                        )
                    },
                    onFailure = { error ->
                        state.copy(
                            apksLoading = false,
                            apksError = error.message ?: "sandbox engine unavailable",
                        )
                    },
                )
            }
        }
    }

    fun apkClearData(packageName: String) = apkSimpleAction("cleared $packageName") {
        ApkPackageManager.clearData(packageName)
    }

    fun apkUninstall(packageName: String) = apkSimpleAction("uninstalled $packageName") {
        ApkPackageManager.uninstall(packageName)
    }

    /**
     * Reclaims the pinned bootstrap archives (≈520 MB observed on device)
     * — verified downloads are disposable once the sandbox is running.
     */
    fun clearDownloads() {
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            val cleared = withContext(Dispatchers.IO) {
                runCatching {
                    val downloads = SandboxPaths.from(appContext).downloads
                    val before = DiskUsage.allocatedBytes(downloads)
                    // Device report: deletion must be VERIFIED — a silent
                    // partial delete left the 520 MB figure untouched.
                    var stuck = 0
                    downloads.listFiles()?.forEach { child ->
                        if (!child.deleteRecursively() && child.exists()) stuck++
                    }
                    val after = DiskUsage.allocatedBytes(downloads)
                    if (stuck > 0) {
                        val left = humanBytes(after)
                        error("could not delete $stuck item(s) in downloads ($left left)")
                    }
                    (before - after).coerceAtLeast(0L) to after
                }
            }
            cleared.fold(
                onSuccess = { (freed, remaining) ->
                    _state.update {
                        it.copy(
                            actionBusy = false,
                            actionMessage = if (remaining <= 0L) {
                                "downloads cleared (${humanBytes(freed)})"
                            } else {
                                "downloads cleared (${humanBytes(freed)} freed, " +
                                    "${humanBytes(remaining)} left)"
                            },
                        )
                    }
                },
                onFailure = { error ->
                    fail(error.message ?: "clear downloads failed")
                },
            )
            refreshStorage()
        }
    }

    /**
     * Installs an APK chosen with ACTION_OPEN_DOCUMENT into the sandbox:
     * staged inside the filesDir jail (standing rule — nothing outside),
     * handed to the BlackBox engine, then removed from staging.
     */
    fun apkInstall(uri: Uri) {
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val staging = File(appContext.filesDir, "staged-apks").apply { mkdirs() }
                    val target = File(staging, "pick-${System.nanoTime()}.apk")
                    val opened = appContext.contentResolver.openInputStream(uri)
                        ?: error("cannot open picked APK")
                    opened.use { input -> target.outputStream().use { input.copyTo(it) } }
                    val relative = target.relativeTo(appContext.filesDir).path
                    val outcome = try {
                        ApkPackageManager.install(appContext, relative)
                    } finally {
                        target.delete()
                    }
                    outcome to relative
                }
            }
            result.fold(
                onSuccess = { (outcome, _) ->
                    _state.update {
                        it.copy(
                            actionBusy = false,
                            actionMessage = if (outcome.success) {
                                "installed ${outcome.packageName}"
                            } else {
                                outcome.message.ifBlank { "install failed" }
                            },
                        )
                    }
                    refreshApks()
                },
                onFailure = { error ->
                    fail(error.message ?: "install failed")
                },
            )
        }
    }

    private fun apkSimpleAction(success: String, block: () -> Unit) {
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            _state.update {
                it.copy(
                    actionBusy = false,
                    actionMessage = result.getOrNull()?.let { success },
                    actionError = result.exceptionOrNull()?.message,
                )
            }
            refreshApks()
        }
    }

    /** Snapshot the live container root into the kubedroid-snapshots dir (zstd-compressed tar). */
    fun createSnapshot() {
        val engine = SandboxRuntime.state.value.engine ?: return
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            val script = "set -e; mkdir -p /root/kubedroid-snapshots; " +
                "ts=\$(date +%Y%m%d-%H%M%S); " +
                "tar --zstd -cf \"/root/kubedroid-snapshots/snapshot-\$ts.tar.zst\" " +
                "--exclude=/root/kubedroid-snapshots / 2>/dev/null; " +
                "echo \"snapshot-\$ts.tar.zst\""
            try {
                val out = exec(engine, script, timeoutMs = 15 * 60_000)
                refreshStorage()
                _state.update {
                    it.copy(actionBusy = false, actionMessage = "Saved ${out.trim().substringAfterLast('\n')}")
                }
            } catch (e: Exception) {
                fail(e.message ?: "snapshot failed")
            }
        }
    }

    /** Stop the runtime, wipe filesDir/sandbox, clear checkpoints, re-hydrate. */
    fun resetSandbox(onDone: () -> Unit) {
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            try {
                SandboxRuntime.resetSandbox()
                _state.value = InspectorUiState()
                onDone()
            } catch (e: Exception) {
                fail(e.message ?: "reset failed")
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(actionMessage = null, actionError = null) }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    InspectorViewModel(context.applicationContext) as T
            }
    }
}

/** Pure marker-stream parser for the skills scan (unit-tested). */
object SkillsScan {

    fun parse(out: String): List<SkillRow> {
        val brokenLinks = mutableSetOf<String>()
        val rows = mutableListOf<SkillRow>()
        var i = 0
        val lines = out.lines()
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.startsWith("@@BROKEN_LINK@") ->
                    brokenLinks += line.removePrefix("@@BROKEN_LINK@")
                line.startsWith("@@BROKEN_SKILL@") -> {
                    val path = line.removePrefix("@@BROKEN_SKILL@")
                    rows += SkillRow(
                        name = path.substringAfterLast('/'),
                        description = null,
                        version = null,
                        malformed = false,
                        error = null,
                        brokenLink = true,
                        markdown = null,
                        path = path,
                    )
                }
                line.startsWith("@@FILE@") -> {
                    val path = line.removePrefix("@@FILE@")
                    val body = StringBuilder()
                    i++
                    while (i < lines.size && lines[i] != "@@END@") {
                        if (body.isNotEmpty()) body.append('\n')
                        body.append(lines[i])
                        i++
                    }
                    val fm = FrontMatterParser.parse(body.toString())
                    rows += SkillRow(
                        name = fm.name ?: path.substringAfterLast('/').substringBefore(".md"),
                        description = fm.description,
                        version = fm.version,
                        malformed = fm.malformed,
                        error = fm.error,
                        brokenLink = false,
                        markdown = body.toString(),
                        path = path,
                        source = fm.source
                            ?: path.substringBeforeLast('/', "").substringAfterLast('/'),
                    )
                }
            }
            i++
        }
        brokenLinks.sorted().forEach { link ->
            rows += SkillRow(
                name = link,
                description = "symlink target is missing",
                version = null,
                malformed = false,
                error = null,
                brokenLink = true,
                markdown = null,
                path = link,
            )
        }
        return rows.sortedBy { it.name.lowercase() }
    }
}
