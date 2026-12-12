package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AgentEngine
import ai.kubedroid.core.agentbridge.AgentEvent
import ai.kubedroid.core.agentbridge.ClaudeCodeAdapter
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.agentbridge.Health
import ai.kubedroid.core.agentbridge.OpenCodeAdapter
import ai.kubedroid.core.data.SecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.data.settingsRepository
import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxPaths
import ai.kubedroid.core.sandbox.SandboxRuntime
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android glue for [ChatController]: builds real engines on top of the
 * booted sandbox, owns per-engine sessions, discovers skills with a one-shot
 * container exec, and copies attachments into the jail. No fake lists: the
 * model list comes from the engine, skills from the container, health from
 * a live handshake.
 */
class WorkspaceViewModel(
    private val appContext: Context,
    private val vault: SecretVault,
) : ViewModel() {

    val chat = ChatController(viewModelScope)

    private val _skills = MutableStateFlow<List<String>>(emptyList())
    val skills: StateFlow<List<String>> = _skills.asStateFlow()

    private val _error = MutableStateFlow<WorkspaceError?>(null)
    val error: StateFlow<WorkspaceError?> = _error.asStateFlow()

    private var paths: SandboxPaths? = null
    private val adapters = mutableMapOf<EngineId, AgentEngine>()
    private val sessions = mutableMapOf<EngineId, String>()
    private var currentEngineId: EngineId = EngineId.OPENCODE
    private var started = false

    /**
     * P0-7: the folder bind the current adapters/sessions were built
     * for. A change (pick or reset) invalidates every cached session —
     * the old guest session was stopped with the old mount.
     */
    private var bindGeneration: String? = null

    /** Set while a switch failed, so Retry re-runs the same switch. */
    private var pendingSwitch: EngineId? = null

    /**
     * Backstop for every launch in this ViewModel (device report, P0):
     * a daemon, socket, or engine exception is captured as an inline
     * banner — it can never propagate to the Android process.
     */
    private val crashHandler = CoroutineExceptionHandler { _, throwable ->
        _error.value = WorkspaceError(
            message = throwable.message ?: throwable::class.java.simpleName,
            detail = throwable.stackTraceToString(),
        )
    }

    /** Idempotent: boots the sandbox's chosen engine and loads its models. */
    fun start() {
        val boundNow = SandboxRuntime.workspaceBind?.second
        if (bindGeneration != boundNow) {
            // P0-7: folder bind changed (or first run) — adapters and
            // cached sessions belong to the OLD mount; drop them so the
            // cold path rebuilds against the new bind (clean restart).
            adapters.clear()
            sessions.clear()
            bindGeneration = boundNow
            started = false
        }
        if (started) return
        started = true
        // P0-6: the No-Login Free Mode toggle (ON by default) must reach
        // the picker — this collector was missing, so the settings switch
        // never changed what the model sheet showed.
        viewModelScope.launch {
            runCatching {
                appContext.settingsRepository().settings.collect { settings ->
                    chat.setFreeModeOnly(settings.freeModeOnly)
                }
            }
        }
        viewModelScope.launch(crashHandler) {
            try {
                runCatching {
                    val fallback = ai.kubedroid.core.data.FallbackStore(appContext)
                    chat.setAutoFallback(fallback.enabled, fallback.order)
                }
                val engineChoice = SandboxRuntime.state.value.engine
                if (engineChoice == null) {
                    started = false
                    _error.value = WorkspaceError(
                        message = "Sandbox engine is not decided yet — finish bootstrap first",
                        detail = "phase=${SandboxRuntime.state.value.phase}",
                    )
                    return@launch
                }
                paths = SandboxPaths.from(appContext)
                val adapter = ensureAdapter(EngineId.OPENCODE)
                if (adapter == null) {
                    started = false
                    return@launch
                }
                attachEngine(EngineId.OPENCODE, adapter)
                reportHealth(adapter)
                discoverSkills()
            } catch (error: Throwable) {
                // Startup must never crash the process — banner + Retry.
                started = false
                _error.value = WorkspaceError(
                    message = error.message ?: error::class.java.simpleName,
                    detail = error.stackTraceToString(),
                )
            }
        }
    }

    /**
     * Set when a cross-engine quota/picker switch must resume the
     * interrupted turn on the new engine (P0-6: switch in 1 tap on
     * quota — including across engines).
     */
    private var resumeAfterSwitch = false

    /** Engine pill: abort the active turn, boot the other runtime, resume. */
    fun switchEngine(target: EngineId) {
        if (target == currentEngineId) return
        pendingSwitch = target
        if (chat.state.value.streaming) chat.abort()
        viewModelScope.launch(crashHandler) {
            try {
                val adapter = ensureAdapter(target) ?: run {
                    resumeAfterSwitch = false
                    return@launch
                }
                attachEngine(target, adapter)
                pendingSwitch = null
                reportHealth(adapter)
                if (resumeAfterSwitch) {
                    resumeAfterSwitch = false
                    chat.retry()
                }
            } catch (error: Throwable) {
                resumeAfterSwitch = false
                _error.value = WorkspaceError(
                    message = error.message ?: error::class.java.simpleName,
                    detail = error.stackTraceToString(),
                )
            }
        }
    }

    /** Banner Retry: re-runs the failed switch, or cold-starts the engine. */
    fun retry() {
        val target = pendingSwitch
        _error.value = null
        if (target != null) {
            pendingSwitch = null
            switchEngine(target)
        } else {
            started = false
            start()
        }
    }

    fun dismissError() {
        _error.value = null
    }

    fun refreshHealth() {
        viewModelScope.launch(crashHandler) {
            try {
                adapters[currentEngineId]?.let { reportHealth(it) }
            } catch (error: Throwable) {
                _error.value = WorkspaceError(
                    message = error.message ?: error::class.java.simpleName,
                    detail = error.stackTraceToString(),
                )
            }
        }
    }

    private suspend fun reportHealth(adapter: AgentEngine) {
        when (val health = adapter.health()) {
            is Health.Up -> _error.value = null
            is Health.Down -> _error.value = WorkspaceError(
                message = health.reason,
                detail = "engine health check reported the runtime is down",
            )
        }
    }

    private suspend fun attachEngine(target: EngineId, adapter: AgentEngine) {
        currentEngineId = target
        val sid = sessions.getOrPut(target) {
            // Phase C2: when a device folder is bound, the agent works in
            // /workspace/project; otherwise the isolated default applies.
            adapter.newSession(
                ai.kubedroid.core.sandbox.SandboxRuntime.workspaceBind?.second
                    ?: PROJECT_DIR,
            )
        }
        chat.attach(adapter, sid)
        chat.setEngineLabel(WorkspaceViewModel.labelFor(target))
        refreshModels(adapter)
    }

    private suspend fun refreshModels(adapter: AgentEngine) {
        val engineModels = runCatching { adapter.listModels() }.getOrElse { error ->
            _error.value = WorkspaceError(
                message = "model list failed: " +
                    (error.message ?: error::class.java.simpleName),
                detail = error.stackTraceToString(),
            )
            emptyList()
        }
        // Phase C1: the OpenCode free catalog needs no login — merged in
        // alongside the engine's own models (engine models stay first so
        // the default selection is unchanged).
        val free = withContext(Dispatchers.IO) {
            runCatching { ai.kubedroid.core.agentbridge.FreeModelCatalog.fetch() }
                .getOrDefault(emptyList())
        }
        if (engineModels.isEmpty() && free.isEmpty()) return
        // P0-4: dedupe by provider/id — OpenCodeAdapter.listModels now
        // carries the free catalog itself, and Claude merges it too.
        val merged = LinkedHashMap<String, ai.kubedroid.core.agentbridge.ModelRef>()
        for (model in engineModels + free) {
            merged.putIfAbsent("${model.provider}/${model.id}", model)
        }
        chat.setModels(merged.values.toList(), chat.state.value.selectedModel)
    }

    private suspend fun ensureAdapter(target: EngineId): AgentEngine? {
        adapters[target]?.let { return it }
        val sandboxPaths = paths ?: return null
        val engineChoice = SandboxRuntime.state.value.engine ?: return null
        // Single-session rule: bring up the guest multiplexer (+ desktop)
        // before any adapter spawns serve/claude children.
        SandboxRuntime.ensureGuestSession()
        if (target == EngineId.OPENCODE) ensureOpenCodePassword()
        val adapter: AgentEngine = when (target) {
            EngineId.OPENCODE -> OpenCodeAdapter(
                paths = sandboxPaths,
                engine = engineChoice,
                vault = vault,
            )
            EngineId.CLAUDE_CODE -> ClaudeCodeAdapter(
                paths = sandboxPaths,
                engine = engineChoice,
                vault = vault,
            )
        }
        adapters[target] = adapter
        adapter.boot()
            .onFailure { error ->
                // P0-4: never attach a dead adapter. The banner keeps the
                // REAL boot error (with the serve stderr tail) — the old
                // code returned the dead adapter anyway and the derived
                // "no cached path prefix" exception overwrote the cause.
                adapters.remove(target)
                _error.value = WorkspaceError(
                    message = error.message ?: error::class.java.simpleName,
                    detail = error.stackTraceToString(),
                )
            }
            .getOrNull() ?: return null
        return adapter
    }

    /**
     * P0-4: picking ANY model in the unified picker switches the active
     * engine to the one that serves it — OpenCode Free -> OpenCode,
     * Claude -> Claude Code.
     */
    fun onModelPicked(model: ai.kubedroid.core.agentbridge.ModelRef) {
        chat.selectModel(model)
        val target = engineForModel(model)
        if (target != currentEngineId) {
            switchEngine(target)
        }
    }

    private suspend fun ensureOpenCodePassword() {
        if (vault.get(VaultKeys.OPENCODE_SERVER_PASSWORD) == null) {
            val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
            vault.set(
                VaultKeys.OPENCODE_SERVER_PASSWORD,
                bytes.joinToString("") { "%02x".format(it) },
            )
        }
    }

    /** One-shot container exec: `ls /root/.agents/skills` (real, not curated). */
    fun discoverSkills() {
        val sandboxPaths = paths ?: return
        val engineChoice = SandboxRuntime.state.value.engine ?: return
        viewModelScope.launch(Dispatchers.IO + crashHandler) {
            runCatching {
                val runner = ContainerRunner(sandboxPaths)
                val result = runner.run(
                    engine = engineChoice,
                    command = listOf(
                        "sh", "-c",
                        "ls -1 /root/.agents/skills 2>/dev/null || true",
                    ),
                    timeoutMs = 10_000,
                )
                result.output.lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.contains(' ') }
                    .toList()
            }.onSuccess { found -> _skills.value = found }
                .onFailure { /* skills are optional — absence shows an empty section */ }
        }
    }

    /**
     * Composer entry point: intercepts the local built-in slash commands
     * (`/models`, `/clear`, `/compact`) exactly like the `/` sheet does —
     * everything else (including `/init` and `/<skill>` prompts) is sent to
     * the active agent unchanged.
     */
    fun submit(turn: OutgoingTurn): Boolean = when (LocalSlash.intercept(turn.text)) {
        LocalSlashAction.OPEN_MODELS -> {
            chat.openSheet(WorkspaceUiState.Sheet.MODELS)
            true
        }
        LocalSlashAction.CLEAR -> {
            slashClear()
            true
        }
        LocalSlashAction.COMPACT -> {
            slashCompact()
            true
        }
        null -> chat.send(turn)
    }

    fun slashClear() = chat.clear()

    /**
     * Quota bar: switch to the candidate and continue the chat — when
     * the candidate lives on the OTHER engine (P0-6: switch any
     * key/account in 1 tap on quota), switch engines first and resume
     * the turn on the new engine.
     */
    fun quotaSwitch(candidate: ai.kubedroid.core.agentbridge.ModelRef) {
        chat.selectModel(candidate)
        val target = engineForModel(candidate)
        if (target != currentEngineId) {
            resumeAfterSwitch = true
            switchEngine(target)
        } else {
            chat.retry()
        }
    }

    fun dismissQuota() = chat.dismissQuota()

    fun slashCompact() {
        viewModelScope.launch(crashHandler) {
            val adapter = adapters[currentEngineId] ?: return@launch
            val sid = sessions[currentEngineId] ?: return@launch
            adapter.compact(sid)
                .onFailure { error ->
                    chat.onEvent(
                        AgentEvent.Failed(
                            code = "compact",
                            detail = error.message ?: error::class.java.simpleName,
                            retryable = false,
                        ),
                    )
                }
        }
    }

    /** `/init` is a real prompt preset — both engines initialize by agent action. */
    fun slashInit() {
        chat.send(
            OutgoingTurn(
                text = "Initialize this project: create the agent instruction file " +
                    "(AGENTS.md or CLAUDE.md) describing the codebase, build, and conventions.",
            ),
        )
    }

    /**
     * Copies picked documents into `filesDir/sandbox/inbox/<uuid>_<name>`
     * (standing jail rule) and returns the guest-visible `inbox/...` paths to
     * embed in the outgoing message.
     */
    suspend fun stageAttachments(uris: List<Uri>): List<String> = withContext(Dispatchers.IO) {
        val sandboxPaths = paths ?: SandboxPaths.from(appContext)
        val inbox = File(sandboxPaths.root, "inbox").apply { mkdirs() }
        uris.mapNotNull { uri ->
            runCatching {
                val name = queryDisplayName(uri) ?: "attachment"
                val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
                val target = File(inbox, "${UUID.randomUUID().toString().take(8)}_$safeName")
                val opened = appContext.contentResolver.openInputStream(uri)
                    ?: error("cannot open $uri")
                opened.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                "inbox/${target.name}"
            }.getOrNull()
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else {
                null
            }
        }
    }.getOrNull()

    override fun onCleared() {
        kotlinx.coroutines.runBlocking {
            adapters.values.forEach { adapter -> runCatching { adapter.shutdown() } }
        }
        super.onCleared()
    }

    companion object {
        private const val PROJECT_DIR = "/root"

        fun labelFor(id: EngineId): String = when (id) {
            EngineId.OPENCODE -> "OpenCode"
            EngineId.CLAUDE_CODE -> "Claude Code"
        }

        /**
         * P0-4: unified picker → engine routing. Models know their source
         * engine; anything unattributed falls back to the provider name
         * (anthropic = Claude Code, everything else = OpenCode).
         */
        fun engineForModel(model: ai.kubedroid.core.agentbridge.ModelRef): EngineId =
            model.sourceEngine
                ?: if (model.provider.equals("anthropic", ignoreCase = true)) {
                    EngineId.CLAUDE_CODE
                } else {
                    EngineId.OPENCODE
                }

        fun factory(context: Context, vault: SecretVault): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(WorkspaceViewModel::class.java))
                    return WorkspaceViewModel(context.applicationContext, vault) as T
                }
            }
    }
}
