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

    // P2: live-catalog refresh status ("Could not refresh Gemini
    // models: HTTP 401") shown with a Retry in the Models sheet.
    private val _modelCatalogStatus = MutableStateFlow<String?>(null)
    val modelCatalogStatus: StateFlow<String?> = _modelCatalogStatus.asStateFlow()

    private var paths: SandboxPaths? = null
    private val adapters = mutableMapOf<EngineId, AgentEngine>()

    /** P1.6-b2: collector feeding the calm boot pill into the chat header. */
    private var bootNoteJob: kotlinx.coroutines.Job? = null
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

    /** P1.3: debounces vault mutations into one serve restart. */
    private var keyRestartInFlight = false

    init {
        // P1.5-b2: send()'s engine-mismatch path hands us the foreign
        // model — switch engines and auto-retry the queued turn instead
        // of stacking dead engine_mismatch cards on the feed.
        chat.onEngineMismatch = { model ->
            resumeAfterSwitch = true
            viewModelScope.launch(crashHandler) {
                switchEngine(model.engine)
            }
        }
        // P1.3 (device video_2 00:00): a saved API key must reach the
        // RUNNING opencode serve — providerEnv is baked at boot, so the
        // Providers dialog's vault write restarts the serve and the
        // `Gemini (API)` group appears without an app restart.
        viewModelScope.launch(crashHandler) {
            ai.kubedroid.core.data.ProviderKeyEvents.events.collect {
                restartOpenCodeForKeys()
            }
        }
    }

    private suspend fun restartOpenCodeForKeys() {
        if (keyRestartInFlight || !started) return
        if (SandboxRuntime.state.value.phase != ai.kubedroid.core.sandbox.BootstrapPhase.COMPLETE) return
        // Adapter not built yet? The next boot reads the vault itself.
        adapters[EngineId.OPENCODE] ?: return
        keyRestartInFlight = true
        try {
            val stale = adapters.remove(EngineId.OPENCODE)
            runCatching { stale?.shutdown() }
            sessions.remove(EngineId.OPENCODE)
            val fresh = ensureAdapter(EngineId.OPENCODE) ?: return // banner set
            if (currentEngineId == EngineId.OPENCODE) {
                attachEngine(EngineId.OPENCODE, fresh)
                reportHealth(fresh)
                refreshModels(fresh)
            } else {
                // Claude is active — still refresh so the configured
                // provider groups show up in the unified picker.
                adapters[currentEngineId]?.let { active -> refreshModels(active) }
            }
        } finally {
            keyRestartInFlight = false
        }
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
        // P1.5-b2: "already on that engine" must mean BOTH the recorded
        // id AND the live chat attachment — a divergence between the two
        // is exactly the state this function has to repair.
        if (target == currentEngineId && chat.attachedEngineId == target) return
        pendingSwitch = target
        if (chat.state.value.streaming) chat.abort()
        viewModelScope.launch(crashHandler) {
            try {
                val adapter = ensureAdapter(target) ?: run {
                    // P1.2: a silent null left the pill on the old engine.
                    resumeAfterSwitch = false
                    pendingSwitch = null
                    if (_error.value == null) {
                        _error.value = WorkspaceError(
                            message = "could not start $target",
                            detail = "see bootstrap state, then Retry",
                        )
                    }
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
        // P1.5-b2: mutate ONLY after every fallible step succeeds — a
        // failed newSession used to leave currentEngineId pointing at an
        // engine with NO chat attachment, and onModelPicked's fast path
        // then skipped attach forever (device: engine_mismatch loop).
        val sid = sessions.getOrPut(target) {
            // Phase C2: when a device folder is bound, the agent works in
            // /workspace/project; otherwise the isolated default applies.
            adapter.newSession(
                ai.kubedroid.core.sandbox.SandboxRuntime.workspaceBind?.second
                    ?: PROJECT_DIR,
            )
        }
        chat.attach(adapter, sid)
        currentEngineId = target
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
        // P2: LIVE per-key catalogs are the primary source — each
        // configured provider's real /models endpoint is queried with
        // the actual credential (Google v1beta, OpenAI/DeepSeek/
        // OpenRouter/Custom Bearer, Anthropic x-api-key). Failures keep
        // the last successful list and surface a Retry status line.
        val live = runCatching {
            ai.kubedroid.core.agentbridge.LiveModelCatalog.refresh(vault)
        }.getOrDefault(emptyList())
        _modelCatalogStatus.value = ai.kubedroid.core.agentbridge.LiveModelCatalog.statusLine()
        // P1.3: curated fallback for every configured API key — the
        // picker keeps a `Gemini (API)` group even while the restarted
        // serve boots or the live endpoint is unreachable; live entries
        // with the same provider+id always win over the curated copy.
        val curated = runCatching {
            ai.kubedroid.core.agentbridge.ConfiguredProviderCatalog.forVault(vault)
        }.getOrDefault(emptyList())
        if (engineModels.isEmpty() && free.isEmpty() && curated.isEmpty() && live.isEmpty()) return
        // P0-4 dedupe + P1.2 engine/auth + P1.3 curated/API headers —
        // one pure, tested merge (ModelMerge.kt). Live beats curated.
        chat.setModels(
            mergeModelLists(engineModels, free, live + curated),
            chat.state.value.selectedModel,
        )
    }

    /** P2: Retry button on the Models sheet status line. */
    fun retryModelCatalog() {
        viewModelScope.launch(crashHandler) {
            val adapter = currentEngineId?.let { adapters[it] }
            if (adapter != null) {
                refreshModels(adapter)
            } else {
                val live = runCatching {
                    ai.kubedroid.core.agentbridge.LiveModelCatalog.refresh(vault)
                }.getOrDefault(emptyList())
                _modelCatalogStatus.value =
                    ai.kubedroid.core.agentbridge.LiveModelCatalog.statusLine()
                if (live.isNotEmpty()) {
                    chat.setModels(
                        mergeModelLists(emptyList(), emptyList(), live),
                        chat.state.value.selectedModel,
                    )
                }
            }
        }
    }

    private suspend fun ensureAdapter(target: EngineId): AgentEngine? {
        adapters[target]?.let { return it }
        // P1.2: these used to return null SILENTLY — the engine never
        // switched while the model pill did (device: "Not logged in").
        val sandboxPaths = paths ?: run {
            _error.value = WorkspaceError(
                message = "workspace paths not ready — cannot start $target",
                detail = "finish bootstrap, then Retry",
            )
            return null
        }
        val engineChoice = SandboxRuntime.state.value.engine ?: run {
            _error.value = WorkspaceError(
                message = "sandbox engine is not decided — cannot start $target",
                detail = "phase=${SandboxRuntime.state.value.phase}",
            )
            return null
        }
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
        // P1.6-b2: publish the calm "Starting OpenCode..." pill while the
        // container warms up; the flow emits null the moment boot settles.
        bootNoteJob?.cancel()
        bootNoteJob = viewModelScope.launch {
            adapter.bootNoteFlow().collect { note -> chat.setBootNote(note) }
        }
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
    /**
     * P1.2 (device video_1 01:57): picking a model must be ATOMIC with
     * the engine switch — the old code committed the model first and
     * switched asynchronously (silently giving up on failure), so the
     * pill said `Flint 1.1 Free` while prompts still went to Claude
     * (`Not logged in · Please run /login`). Now: ensure + attach the
     * model's engine FIRST, commit the selection only when the switch
     * succeeded, and never leave model/engine divergent.
     */
    fun onModelPicked(model: ai.kubedroid.core.agentbridge.ModelRef) {
        val target = engineForModel(model)
        // P1.5-b2: the fast path is only safe when the chat is actually
        // ATTACHED to that engine — a stale currentEngineId must fall
        // through to a real attach instead of committing a foreign model.
        if (target == currentEngineId && chat.attachedEngineId == target) {
            chat.selectModel(model)
            return
        }
        viewModelScope.launch(crashHandler) {
            val adapter = ensureAdapter(target) ?: return@launch // banner already set
            attachEngine(target, adapter)
            chat.selectModel(model)
            reportHealth(adapter)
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
        /** P1.2: explicit on every ModelRef — no provider heuristics. */
        fun engineForModel(model: ai.kubedroid.core.agentbridge.ModelRef): EngineId =
            model.engine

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
