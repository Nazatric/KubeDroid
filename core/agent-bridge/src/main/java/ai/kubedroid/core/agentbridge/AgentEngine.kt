package ai.kubedroid.core.agentbridge

/** Engine identities surfaced in the UI and persisted with sessions. */
enum class EngineId { OPENCODE, CLAUDE_CODE }

/**
 * How a model is authenticated (P1.2): FREE = no-login OpenCode catalog,
 * ACCOUNT = browser/device OAuth credential in the engine's auth file,
 * API_KEY = a vault key configured in Providers & Auth.
 */
enum class AuthSource { FREE, ACCOUNT, API_KEY }

/** Model identity + the metadata the picker renders. */
data class ModelRef(
    val provider: String,
    val id: String,
    val displayName: String,
    val isFree: Boolean,
    val contextWindow: Long?,
    val reasoning: Boolean,
    /**
     * Thinking effort levels this model actually supports, straight from
     * provider/model metadata (`capabilities.reasoning.effort` /
     * `reasoning_options`). Empty = unknown (generic ladder fallback);
     * [reasoning] false = no Thinking pill at all.
     */
    val reasoningEfforts: List<String> = emptyList(),
    /**
     * P1.2: NON-NULL — every model knows the engine that serves it.
     * Picking a model switches `activeEngine` to exactly this value and
     * prompts are dispatched only to it (OpenCode Free / opencode
     * endpoints / API-key providers -> [EngineId.OPENCODE], the Claude
     * list -> [EngineId.CLAUDE_CODE]). No provider heuristics at send
     * time — a mismatch is refused, never routed to the wrong engine.
     */
    val engine: EngineId,
    /** P1.2: FREE / ACCOUNT / API_KEY — drives the picker auth badge. */
    val authSource: AuthSource = if (isFree) AuthSource.FREE else AuthSource.API_KEY,
    /** Optional picker group header (e.g. `Gemini (API)`), else [provider]. */
    val groupLabel: String? = null,
)

/** Engine-normalized reasoning effort (`off|low|medium|high|max`). */
data class ReasoningEffort(val id: String) {
    companion object {
        val OFF = ReasoningEffort("off")
        val LOW = ReasoningEffort("low")
        val MEDIUM = ReasoningEffort("medium")
        val HIGH = ReasoningEffort("high")
        val MAX = ReasoningEffort("max")
        val ALL = listOf(OFF, LOW, MEDIUM, HIGH, MAX)
    }
}

enum class AgentMode { BUILD, PLAN }

/**
 * Every observable step of one assistant turn. The chat feed renders these
 * 1:1; `Failed` always carries a technical code + retryable flag so the UI
 * can show an error card with a working Retry instead of a dead end.
 */
sealed interface AgentEvent {
    data class Started(val sessionId: String) : AgentEvent

    data class Thinking(
        val text: String,
        val elapsedMs: Long,
        val tokens: Int?,
    ) : AgentEvent

    data class TextDelta(val text: String) : AgentEvent

    data class ToolCall(
        val id: String,
        val name: String,
        val inputJson: String,
        val status: Status,
    ) : AgentEvent {
        enum class Status { RUNNING, OK, ERROR }
    }

    data class ToolResult(val id: String, val output: String, val isError: Boolean) : AgentEvent

    data class Diff(val unified: String) : AgentEvent

    data class Usage(val input: Int, val output: Int, val costUsd: Double?) : AgentEvent

    data class Completed(val stopReason: String) : AgentEvent

    data class Failed(val code: String, val detail: String, val retryable: Boolean) : AgentEvent
}

sealed interface Health {
    data class Up(val version: String) : Health
    data class Down(val reason: String) : Health
}

/**
 * Contract every backend implements (ARCHITECTURE §5). Implementations spawn
 * their engine inside the Linux sandbox — never on the Android host — and
 * surface every failure as [AgentEvent.Failed] with a technical code.
 */
interface AgentEngine {
    val id: EngineId

    /** Spawns the server/process and verifies the handshake. Idempotent. */
    suspend fun boot(): Result<Unit>

    /**
     * P1.6-b2: calm boot status for the header pill ("Starting
     * OpenCode...") while a cold container warms up; null when idle.
     */
    fun bootNoteFlow(): kotlinx.coroutines.flow.Flow<String?> =
        kotlinx.coroutines.flow.flowOf(null)

    suspend fun listModels(): List<ModelRef>

    suspend fun newSession(projectDir: String): String

    fun send(
        sessionId: String,
        text: String,
        model: ModelRef?,
        effort: ReasoningEffort?,
        mode: AgentMode,
        /**
         * P2 B2: real multimodal attachments (local paths staged from
         * the picker). Engines that speak file parts (OpenCode v2.5.1
         * `PromptInput.FileAttachment`) forward them so vision models
         * SEE the image; engines without file support ignore them.
         */
        files: List<String> = emptyList(),
    ): kotlinx.coroutines.flow.Flow<AgentEvent>

    suspend fun abort(sessionId: String)

    /**
     * Requests an in-session compaction. Engines without a native compaction
     * endpoint return a failure — the UI surfaces it honestly instead of
     * pretending the context was compacted.
     */
    suspend fun compact(sessionId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("${id.name} has no compaction endpoint"))

    /** Engine-agnostic session handle for persistence/resume. */
    suspend fun resume(sessionId: String): String

    suspend fun health(): Health

    suspend fun shutdown()
}
