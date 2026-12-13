package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AgentEngine
import ai.kubedroid.core.agentbridge.AgentEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Quota / rate-limit detection (Phase C1): the inline fallback bar
 * fires on any engine error that smells like 429/quota exhaustion.
 * Pure — unit tested.
 */
internal fun isQuotaFailure(text: String): Boolean =
    Regex(
        "(?i)\\b429\\b|rate[ _-]?limit|quota|resource[ _-]?exhausted|too many requests",
    ).containsMatchIn(text)

/**
 * Same-list alternatives for "Switch to <B> & Continue": everything but
 * the failed model, same provider first (history lives in the engine
 * session, so candidates stay on the current engine's model list).
 */
internal fun quotaCandidates(
    models: List<ai.kubedroid.core.agentbridge.ModelRef>,
    selected: ai.kubedroid.core.agentbridge.ModelRef?,
): List<ai.kubedroid.core.agentbridge.ModelRef> = models
    .filter { !(it.id == selected?.id && it.provider == selected?.provider) }
    .sortedByDescending { selected != null && it.provider == selected.provider }
    .take(3)

/**
 * Pure session state machine (ARCHITECTURE §7.2): applies [AgentEvent]s to
 * the feed, owns send/abort/retry, and never touches Android APIs — the
 * ViewModel supplies the engine and the scope, tests supply both as fakes.
 *
 * State: STOPPED -> STARTING -> STREAMING -> IDLE, with Failed rendering an
 * [ErrorCard] whose Retry re-sends the last user turn on the same session.
 */
class ChatController(
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(WorkspaceUiState())
    val state: StateFlow<WorkspaceUiState> = _state.asStateFlow()

    private var engine: AgentEngine? = null
    private var sessionId: String? = null
    private var turnJob: Job? = null
    private var lastUserTurn: OutgoingTurn? = null
    private var lastUserKey: String = ""
    private var assistantKey: String = ""
    private var errorAttempt = 0

    /**
     * P1.5-b2 (device: stacked `engine_mismatch` cards under a
     * committed foreign-model pill): when the selected model runs on a
     * different engine than the attached one, [send] records the turn
     * and invokes this instead of rendering error cards. The host
     * switches engines, attaches, and auto-retries — transparent to the
     * user. Null (tests without a host) falls back to ONE deduped card.
     */
    var onEngineMismatch: ((ai.kubedroid.core.agentbridge.ModelRef) -> Unit)? = null

    /** Tool id -> first RUNNING timestamp, for the timeline duration. */
    private val toolStartedAt = mutableMapOf<String, Long>()

    fun attach(engine: AgentEngine, sessionId: String) {
        this.engine = engine
        this.sessionId = sessionId
    }

    /** Engine the feed is attached to right now (null = nothing attached). */
    val attachedEngineId: ai.kubedroid.core.agentbridge.EngineId?
        get() = engine?.id

    fun setModels(models: List<ai.kubedroid.core.agentbridge.ModelRef>, selected: ai.kubedroid.core.agentbridge.ModelRef?) {
        _state.update {
            it.copy(
                models = models,
                selectedModel = selected ?: it.selectedModel ?: models.firstOrNull(),
            )
        }
    }

    fun selectModel(model: ai.kubedroid.core.agentbridge.ModelRef) =
        _state.update { it.copy(selectedModel = model, sheet = null) }

    fun setEffort(effort: String) = _state.update { it.copy(effort = effort) }

    fun setPlanMode(plan: Boolean) = _state.update { it.copy(planMode = plan) }

    fun setFreeModeOnly(free: Boolean) = _state.update {
        it.copy(
            freeModeOnly = free,
            selectedModel = if (free) it.models.firstOrNull { m -> m.isFree } else it.selectedModel,
        )
    }

    fun openSheet(sheet: WorkspaceUiState.Sheet?) = _state.update { it.copy(sheet = sheet) }

    fun setEngineLabel(label: String) = _state.update { it.copy(engineLabel = label) }

    /** P1.6-b2: calm cold-boot pill ("Starting OpenCode...") — never red. */
    fun setBootNote(note: String?) = _state.update { it.copy(bootNote = note) }

    fun toggleThinking(key: String) = _state.update { state ->
        state.copy(
            items = state.items.map { item ->
                if (item is AssistantMessage && item.key == key) {
                    item.copy(thinkingExpanded = !item.thinkingExpanded)
                } else {
                    item
                }
            },
        )
    }

    fun setShellOpen(open: Boolean) = _state.update { it.copy(shellOpen = open) }

    /** Auto-Fallback Order from Settings (persisted by FallbackStore). */
    fun setAutoFallback(enabled: Boolean, order: List<String>) =
        _state.update { it.copy(autoFallback = enabled, fallbackOrder = order) }

    fun dismissQuota() = _state.update { it.copy(quotaHit = null) }

    fun visibleModels(): List<ai.kubedroid.core.agentbridge.ModelRef> =
        if (_state.value.freeModeOnly) {
            // P1.5-b3: free mode hides ACCOUNT-only models, but a
            // CONFIGURED API key must stay visible — the device saved a
            // Gemini profile, the canonical slot was written, and the
            // picker still showed zero Gemini models because `isFree`
            // filtered every API-key model out.
            _state.value.models.filter {
                it.isFree ||
                    it.authSource == ai.kubedroid.core.agentbridge.AuthSource.API_KEY
            }
        } else {
            _state.value.models
        }

    /** Sends a user turn; returns false when the engine is busy or missing. */
    fun send(turn: OutgoingTurn): Boolean {
        val activeEngine = engine ?: return false
        val sid = sessionId ?: return false
        if (_state.value.streaming) return false
        val text = turn.text.trim()
        if (text.isEmpty() && turn.attachments.isEmpty()) return false
        // P1.5-b2: queue the turn BEFORE the mismatch check so the
        // post-switch auto-retry dispatches exactly this turn.
        lastUserTurn = turn
        // P1.2: never dispatch a model to the engine that does not serve
        // it (device: Claude serving an OpenCode Free pick → "Not logged
        // in"). P1.5-b2 heals transparently through onEngineMismatch
        // instead of stacking dead engine_mismatch cards.
        if (refuseOnEngineMismatch(activeEngine)) return false

        val userKey = "user-${System.nanoTime()}"
        lastUserKey = userKey
        assistantKey = "assistant-$userKey"
        errorAttempt = 0

        _state.update { state ->
            state.copy(
                items = state.items.filterNot { it is ErrorCard } + UserMessage(
                    key = userKey,
                    text = text,
                    attachmentNames = turn.attachments.map { it.substringAfterLast('/') },
                ) + AssistantMessage(key = assistantKey),
                streaming = true,
                sheet = null,
                quotaHit = null,
            )
        }
        startTurn(activeEngine, sid, text, turn.attachments)
        return true
    }

    /**
     * P1.2 gate: the selected model must be served by the attached
     * engine. On mismatch an ErrorCard is emitted and the turn is NOT
     * queued — [WorkspaceViewModel.onModelPicked] heals the divergence
     * by switching the engine atomically.
     */
    private fun refuseOnEngineMismatch(activeEngine: AgentEngine): Boolean {
        val selected = _state.value.selectedModel
        if (selected == null || selected.engine == activeEngine.id) return false
        val heal = onEngineMismatch
        if (heal != null) {
            // Transparent heal: the host switches engines, attaches, and
            // auto-retries [lastUserTurn]. Selection stays untouched
            // until the switch lands — never a fake success, never a
            // stack of dead cards.
            heal(selected)
            return true
        }
        // Fallback when no host is wired (unit tests): ONE deduped card.
        onEvent(
            AgentEvent.Failed(
                code = "engine_mismatch",
                detail = "model ${selected.displayName} runs on ${selected.engine}, " +
                    "but the active engine is ${activeEngine.id} — pick the model again",
                retryable = false,
            ),
        )
        return true
    }

    /** Re-sends the last user turn on the same session (error-card Retry). */
    fun retry(): Boolean {
        if (_state.value.streaming) return false
        val turn = lastUserTurn ?: return false
        val activeEngine = engine ?: return false
        val sid = sessionId ?: return false
        if (refuseOnEngineMismatch(activeEngine)) return false
        errorAttempt += 1

        _state.update { state ->
            state.copy(
                items = state.items.filterNot { it is ErrorCard } + UserMessage(
                    key = "retry-$errorAttempt-${System.nanoTime()}",
                    text = turn.text,
                    attachmentNames = turn.attachments.map { it.substringAfterLast('/') },
                ) + AssistantMessage(key = "retry-assistant-$errorAttempt"),
                streaming = true,
            )
        }
        startTurn(activeEngine, sid, turn.text)
        return true
    }

    fun abort() {
        val sid = sessionId ?: return
        turnJob?.cancel()
        turnJob = null
        engine?.let { active ->
            scope.launch { runCatching { active.abort(sid) } }
        }
        _state.update { state ->
            state.copy(
                streaming = false,
                items = state.items.map { item ->
                    if (item is AssistantMessage && !item.done) item.copy(done = true) else item
                },
            )
        }
    }

    fun clear() {
        abort()
        _state.update { it.copy(items = emptyList(), streaming = false) }
    }

    private fun startTurn(
        activeEngine: AgentEngine,
        sid: String,
        text: String,
        files: List<String> = emptyList(),
    ) {
        val s = _state.value
        turnJob?.cancel()
        turnJob = scope.launch {
            try {
                activeEngine.send(
                    sessionId = sid,
                    text = text,
                    model = s.selectedModel,
                    effort = ai.kubedroid.core.agentbridge.ReasoningEffort(s.effort),
                    mode = if (s.planMode) {
                        ai.kubedroid.core.agentbridge.AgentMode.PLAN
                    } else {
                        ai.kubedroid.core.agentbridge.AgentMode.BUILD
                    },
                    // P2 B2: REAL image parts — the OpenCode engine maps
                    // these to PromptInput.FileAttachment so vision models
                    // see turn-1 attachments (never a text placeholder).
                    files = files,
                ).collect { event -> onEvent(event) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onEvent(
                    AgentEvent.Failed(
                        code = "engine",
                        detail = error.message ?: error::class.java.simpleName,
                        retryable = true,
                    ),
                )
            } finally {
                _state.update { it.copy(streaming = false) }
            }
        }
    }

    /** One-shot auto-fallback pick computed inside the state update. */
    private var autoFallbackModel: ai.kubedroid.core.agentbridge.ModelRef? = null

    /** Applies one engine event to the feed. Internal for tests. */
    fun onEvent(event: AgentEvent) {
        autoFallbackModel = null
        _state.update { state ->
            val items = state.items.toMutableList()
            when (event) {
                is AgentEvent.Started -> {
                    // Session may be assigned lazily (claude result lines).
                    if (event.sessionId.isNotBlank()) sessionId = event.sessionId
                    state.copy(
                        items = items.apply { if (isEmpty()) add(AssistantMessage(assistantKey)) },
                        quotaHit = null,
                    )
                }

                is AgentEvent.TextDelta -> {
                    val index = items.indexOfLast { it is AssistantMessage && !it.done }
                    if (index >= 0) {
                        val msg = items[index] as AssistantMessage
                        items[index] = msg.copy(text = msg.text + event.text)
                    }
                    state.copy(items = items)
                }

                is AgentEvent.Thinking -> {
                    val index = items.indexOfLast { it is AssistantMessage && !it.done }
                    if (index >= 0) {
                        val msg = items[index] as AssistantMessage
                        items[index] = msg.copy(thinking = msg.thinking + event.text)
                    }
                    state.copy(items = items)
                }

                is AgentEvent.ToolCall -> {
                    val index = items.indexOfLast { it is AssistantMessage && !it.done }
                    if (index >= 0) {
                        val msg = items[index] as AssistantMessage
                        val existing = msg.tools.indexOfFirst { it.id == event.id }
                        val now = System.currentTimeMillis()
                        val started = toolStartedAt.getOrPut(event.id) { now }
                        val finished = event.status != AgentEvent.ToolCall.Status.RUNNING
                        val card = ToolCard(
                            id = event.id,
                            name = event.name,
                            inputJson = event.inputJson,
                            status = event.status,
                            output = if (existing >= 0) msg.tools[existing].output else null,
                            isError = event.status == AgentEvent.ToolCall.Status.ERROR,
                            durationMs = if (finished) {
                                toolStartedAt.remove(event.id)?.let { now - it }
                            } else {
                                null
                            },
                        )
                        items[index] = if (existing >= 0) {
                            msg.copy(tools = msg.tools.toMutableList().apply { set(existing, card) })
                        } else {
                            msg.copy(tools = msg.tools + card)
                        }
                    }
                    state.copy(items = items)
                }

                is AgentEvent.ToolResult -> {
                    val index = items.indexOfLast { it is AssistantMessage && !it.done }
                    if (index >= 0) {
                        val msg = items[index] as AssistantMessage
                        val existing = msg.tools.indexOfFirst { it.id == event.id }
                        if (existing >= 0) {
                            val updated = msg.tools[existing].copy(
                                output = event.output,
                                isError = event.isError,
                            )
                            items[index] =
                                msg.copy(tools = msg.tools.toMutableList().apply { set(existing, updated) })
                        }
                    }
                    state.copy(items = items)
                }

                is AgentEvent.Usage -> {
                    val index = items.indexOfLast { it is AssistantMessage && !it.done }
                    if (index >= 0) {
                        val msg = items[index] as AssistantMessage
                        items[index] = msg.copy(
                            inputTokens = event.input,
                            outputTokens = event.output,
                            costUsd = event.costUsd,
                        )
                    }
                    state.copy(items = items)
                }

                is AgentEvent.Completed -> {
                    val index = items.indexOfLast { it is AssistantMessage && !it.done }
                    if (index >= 0) {
                        items[index] = (items[index] as AssistantMessage).copy(done = true)
                    }
                    state.copy(items = items)
                }

                is AgentEvent.Failed -> {
                    val index = items.indexOfLast { it is AssistantMessage && !it.done }
                    if (index >= 0) {
                        items[index] = (items[index] as AssistantMessage).copy(done = true)
                    }
                    val card = ErrorCard(
                        key = "error-$errorAttempt-${System.nanoTime()}",
                        code = event.code,
                        detail = event.detail,
                        retryable = event.retryable,
                        attempt = errorAttempt,
                    )
                    // P1.5-b2: never stack duplicates — a repeated
                    // failure replaces the trailing card of the SAME code.
                    val trailing = items.indexOfLast { it is ErrorCard }
                    if (trailing >= 0 && (items[trailing] as ErrorCard).code == event.code) {
                        items[trailing] = card
                    } else {
                        items.add(card)
                    }
                    // Phase C1: surface the quota bar (or auto-continue).
                    val hit = if (isQuotaFailure("${event.code} ${event.detail}")) {
                        val selected = state.selectedModel
                        QuotaHit(
                            failedProvider = selected?.provider
                                ?: state.engineLabel.ifBlank { "provider" },
                            failedModel = selected?.displayName
                                ?: state.engineLabel.ifBlank { "model" },
                            candidates = quotaCandidates(state.models, selected),
                        ).takeIf { it.candidates.isNotEmpty() }
                    } else {
                        null
                    }
                    if (hit != null && state.autoFallback) {
                        // P1.2: auto-continue only with a candidate the
                        // ATTACHED engine serves — a cross-engine jump
                        // must go through WorkspaceViewModel.quotaSwitch
                        // (attach + session), never through retry().
                        val attachedEngine = engine?.id
                        val sameEngine = hit.candidates.filter { candidate ->
                            attachedEngine == null || candidate.engine == attachedEngine
                        }
                        val order = state.fallbackOrder
                        val next = sameEngine.firstOrNull { candidate ->
                            order.isEmpty() ||
                                order.contains("${candidate.provider}/${candidate.id}")
                        } ?: sameEngine.firstOrNull()
                        autoFallbackModel = next
                    }
                    state.copy(items = items, quotaHit = hit)
                }

                is AgentEvent.Diff -> state.copy(items = items)
            }
        }
        // Auto-Fallback Order: switch + continue with FULL history on the
        // same engine session (never nested inside the update above —
        // MutableStateFlow.update may retry its lambda).
        autoFallbackModel?.let { model ->
            autoFallbackModel = null
            _state.update { it.copy(selectedModel = model, quotaHit = null) }
            // Deferred: the failed turn's finally must clear `streaming`
            // before retry() may start the continuation turn.
            scope.launch { retry() }
        }
    }
}
