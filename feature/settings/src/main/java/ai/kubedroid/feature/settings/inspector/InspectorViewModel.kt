package ai.kubedroid.feature.settings.inspector

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import ai.kubedroid.core.mcpserver.McpProbe
import ai.kubedroid.core.sandbox.ContainerRunner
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
)

data class ToolInventory(
    val apt: List<String>,
    val npm: List<String>,
    val pip: List<String>,
)

data class StorageItem(val label: String, val bytes: Long)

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

    private val _state = MutableStateFlow(InspectorUiState())
    val state: StateFlow<InspectorUiState> = _state.asStateFlow()

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    init {
        refreshMcp()
        refreshSkills()
        refreshTools()
        refreshStorage()
    }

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

    // ------------------------------------------------------------- MCP tab

    fun refreshMcp() {
        val engine = SandboxRuntime.state.value.engine
        if (engine == null) {
            _state.update { it.copy(bootstrapped = false, mcpRows = emptyList(), mcpScanError = null) }
            return
        }
        _state.update { it.copy(bootstrapped = true, mcpScanning = true, mcpScanError = null) }
        viewModelScope.launch {
            runCatching { scanConfigs(engine) }
                .onSuccess { entries ->
                    _state.update {
                        it.copy(
                            mcpScanning = false,
                            mcpRows = entries.map { e -> McpRowState(e) },
                        )
                    }
                    entries.forEach { entry -> probe(entry.name) }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(mcpScanning = false, mcpScanError = error.message ?: "scan failed")
                    }
                }
        }
    }

    /** One entry's live JSON-RPC probe (HTTP/SSE or in-sandbox stdio). */
    fun probe(name: String) {
        val engine = SandboxRuntime.state.value.engine ?: return
        val row = _state.value.mcpRows.firstOrNull { it.entry.name == name } ?: return
        _state.update { s ->
            s.copy(mcpRows = s.mcpRows.map { if (it.entry.name == name) it.copy(probe = ProbeUi.Loading) else it })
        }
        viewModelScope.launch {
            val paths = SandboxPaths.from(appContext)
            val result = runCatching {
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
                        return@runCatching McpProbe.ProbeResult(ok = false, error = t.reason)
                }
            }.getOrElse { error ->
                McpProbe.ProbeResult(ok = false, error = error.message ?: error::class.java.simpleName)
            }
            _state.update { s ->
                s.copy(
                    mcpRows = s.mcpRows.map { r ->
                        if (r.entry.name != name) r
                        else r.copy(
                            probe = if (result.ok) {
                                ProbeUi.Working(result.tools, result.latencyMs, result.serverInfo)
                            } else {
                                ProbeUi.Broken(result.error ?: "probe failed")
                            },
                        )
                    },
                )
            }
        }
    }

    fun probeAll() = _state.value.mcpRows.forEach { probe(it.entry.name) }

    fun toggleExpanded(name: String) {
        _state.update { s ->
            s.copy(mcpRows = s.mcpRows.map { if (it.entry.name == name) it.copy(expanded = !it.expanded) else it })
        }
    }

    /** Raw config text for the "View Config" dialog (jq-validated JSON). */
    fun viewConfig(source: McpSource) {
        val engine = SandboxRuntime.state.value.engine ?: return
        viewModelScope.launch {
            val file = when (source) {
                McpSource.OPENCODE -> "/root/.config/opencode/opencode.json"
                McpSource.CLAUDE -> "/root/.claude/.mcp.json"
            }
            runCatching { exec(engine, "cat '$file' 2>/dev/null || echo '{}'") }
                .onSuccess { text ->
                    val pretty = runCatching {
                        json.parseToJsonElement(text).toString()
                    }.getOrDefault(text)
                    _state.update { it.copy(configText = source to pretty) }
                }
                .onFailure { e -> toastError(e) }
        }
    }

    fun closeConfig() = _state.update { it.copy(configText = null) }

    /**
     * Remove one server from its config — jq `del()` + atomic rename, so
     * every other key in the file is preserved byte-for-byte.
     */
    fun removeServer(name: String) {
        val engine = SandboxRuntime.state.value.engine ?: return
        val row = _state.value.mcpRows.firstOrNull { it.entry.name == name } ?: return
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            val file = when (row.entry.source) {
                McpSource.OPENCODE -> "/root/.config/opencode/opencode.json"
                McpSource.CLAUDE -> "/root/.claude/.mcp.json"
            }
            val key = when (row.entry.source) {
                McpSource.OPENCODE -> ".mcp"
                McpSource.CLAUDE -> ".mcpServers"
            }
            runCatching {
                exec(
                    engine,
                    "f='$file'; [ -s \"\$f\" ] || printf '{}' > \"\$f\"; " +
                        "jq -e . \"\$f\" >/dev/null 2>&1 || { echo 'config is not valid JSON'; exit 1; }; " +
                        "tmp=\"\$f.tmp\"; jq 'del(${key}[\"${jqString(name)}\"])' \"\$f\" > \"\$tmp\" && " +
                        "jq -e . \"\$tmp\" >/dev/null && mv \"\$tmp\" \"\$f\"",
                    timeoutMs = 15_000,
                )
            }.onSuccess {
                refreshMcp()
                _state.update { it.copy(actionBusy = false, actionMessage = "Removed $name") }
            }.onFailure { e ->
                _state.update {
                    it.copy(actionBusy = false, actionError = e.message ?: "remove failed")
                }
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
            runCatching { scanSkills(engine) }
                .onSuccess { rows -> _state.update { it.copy(skillsLoading = false, skills = rows) } }
                .onFailure { e ->
                    _state.update { it.copy(skillsLoading = false, skillsError = e.message ?: "scan failed") }
                }
        }
    }

    // ------------------------------------------------------- Tools & Storage

    fun refreshTools() {
        val engine = SandboxRuntime.state.value.engine
        if (engine == null) return
        _state.update { it.copy(inventoryLoading = true, inventoryError = null) }
        viewModelScope.launch {
            runCatching {
                val apt = exec(engine, "apt-mark showmanual 2>/dev/null || true", 30_000)
                val npm = exec(engine, "npm -g list --depth=0 2>/dev/null || true", 60_000)
                val npmNames = npm.lineSequence()
                    .mapNotNull { Regex("(?:├──|└──)\\s+(.+)").find(it)?.groupValues?.get(1)?.trim() }
                    .map { raw -> raw.substringBeforeLast('@').takeIf { '@' in raw } ?: raw }
                    .toList()
                val pip = exec(engine, "pip list 2>/dev/null || pip3 list 2>/dev/null || true", 60_000)
                ToolInventory(
                    apt = apt.lines().filter { it.isNotBlank() }.sorted(),
                    npm = npmNames,
                    pip = pip.lines().map { it.trim() }
                        .filter { it.isNotBlank() && !it.startsWith('-') && !it.contains("Location:") }
                        .drop(1),
                )
            }.onSuccess { inv ->
                _state.update { it.copy(inventoryLoading = false, inventory = inv) }
            }.onFailure { e ->
                _state.update { it.copy(inventoryLoading = false, inventoryError = e.message ?: "inventory failed") }
            }
        }
    }

    fun refreshStorage() {
        _state.update { it.copy(storageLoading = true) }
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val root = SandboxPaths.from(appContext).root
                if (!root.isDirectory) return@withContext emptyList()
                root.listFiles()?.map { child ->
                    StorageItem(child.name, dirSize(child))
                }?.filter { it.bytes > 0 }
                    ?.sortedByDescending { it.bytes }
                    ?: emptyList()
            }
            _state.update { it.copy(storageLoading = false, storage = items) }
        }
    }

    /** Snapshot the live container root to `…/kubedroid-snapshots/*.tar.zst`. */
    fun createSnapshot() {
        val engine = SandboxRuntime.state.value.engine ?: return
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            runCatching {
                exec(
                    engine,
                    "set -e; mkdir -p /root/kubedroid-snapshots; " +
                        "ts=$(date +%Y%m%d-%H%M%S); " +
                        "tar --zstd -cf \"/root/kubedroid-snapshots/snapshot-\$ts.tar.zst\" " +
                        "--exclude=/root/kubedroid-snapshots / 2>/dev/null; " +
                        "echo \"snapshot-\$ts.tar.zst\"",
                    timeoutMs = 15 * 60_000,
                ).trim().substringAfterLast('\n')
            }.onSuccess { name ->
                refreshStorage()
                _state.update { it.copy(actionBusy = false, actionMessage = "Saved $name") }
            }.onFailure { e ->
                _state.update { it.copy(actionBusy = false, actionError = e.message ?: "snapshot failed") }
            }
        }
    }

    /** Stop the runtime, wipe filesDir/sandbox, clear checkpoints, re-hydrate. */
    fun resetSandbox(onDone: () -> Unit) {
        _state.update { it.copy(actionBusy = true, actionError = null, actionMessage = null) }
        viewModelScope.launch {
            runCatching { SandboxRuntime.resetSandbox() }
                .onSuccess {
                    _state.value = InspectorUiState()
                    onDone()
                }
                .onFailure { e ->
                    _state.update { it.copy(actionBusy = false, actionError = e.message ?: "reset failed") }
                }
        }
    }

    fun consumeMessage() = _state.update { it.copy(actionMessage = null, actionError = null) }

    // --------------------------------------------------------------- helpers

    private suspend fun scanConfigs(engine: EngineChoice): List<McpServerEntry> {
        val oc = exec(
            engine,
            "f=/root/.config/opencode/opencode.json; " +
                "jq -c '(.mcp // {}) | with_entries(select(.value | type == \"object\"))' \"\$f\" 2>/dev/null || echo '{}'",
        )
        val cl = exec(
            engine,
            "f=/root/.claude/.mcp.json; " +
                "jq -c '(.mcpServers // {}) | with_entries(select(.value | type == \"object\"))' \"\$f\" 2>/dev/null || echo '{}'",
        )
        return McpConfigScan.parse(McpSource.OPENCODE, oc) + McpConfigScan.parse(McpSource.CLAUDE, cl)
    }

    private suspend fun scanSkills(engine: EngineChoice): List<SkillRow> {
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
        val out = exec(engine, script, timeoutMs = 20_000)
        return parseSkillsOutput(out)
    }

    private fun parseSkillsOutput(out: String): List<SkillRow> = SkillsScan.parse(out)

    private fun stdioCommand(t: McpTransport.Stdio): String {
        val exports = t.env.entries.filter { (k, _) ->
            Regex("^[A-Za-z_][A-Za-z0-9_]*$").matches(k)
        }.joinToString("") { (k, v) -> "export $k=${shellQuote(v)}; " }
        return exports + listOf(t.command).plus(t.args).joinToString(" ") { shellQuote(it) }
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\"'\"'") + "'"

    /** Escapes a string for embedding inside a jq program. */
    private fun jqString(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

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

    private fun toastError(error: Throwable) {
        _state.update { it.copy(actionError = error.message ?: "command failed") }
    }

    private fun dirSize(file: File): Long {
        if (file.isFile) return file.length()
        var total = 0L
        file.listFiles()?.forEach { child -> total += dirSize(child) }
        return total
    }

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
    fun parse(out: String): List<SkillRow> {        val brokenLinks = mutableSetOf<String>()
        val rows = mutableListOf<SkillRow>()
        var i = 0
        val lines = out.lines()
        while (i < lines.size) {
            val line = lines[i]
            when {
                line.startsWith("@@BROKEN_LINK@") -> brokenLinks += line.removePrefix("@@BROKEN_LINK@")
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
                    )
                }
            }
            i++
        }
        if (brokenLinks.isNotEmpty()) {
            // Surface dead agent-dir symlinks as their own rows.
            rows += brokenLinks.sorted().map { link ->
                SkillRow(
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
        }
        return rows.sortedBy { it.name.lowercase() }
        }
}
