package ai.kubedroid.core.agentbridge

/** Engine identities surfaced in the UI and persisted with sessions. */
enum class EngineId { OPENCODE, CLAUDE_CODE }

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
     * Which engine SERVED this model (P0-4): picking a model in the
     * unified picker auto-switches the active engine to it — OpenCode
     * Free catalog / opencode endpoints -> [EngineId.OPENCODE], the
     * Claude list -> [EngineId.CLAUDE_CODE]. Null = unknown, resolved
     * from [provider] heuristics.
     */
    val sourceEngine: EngineId? = null,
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

    suspend fun listModels(): List<ModelRef>

    suspend fun newSession(projectDir: String): String

    fun send(
        sessionId: String,
        text: String,
        model: ModelRef?,
        effort: ReasoningEffort?,
        mode: AgentMode,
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
