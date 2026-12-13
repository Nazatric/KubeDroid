package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AgentEvent
import ai.kubedroid.core.agentbridge.ModelRef
import androidx.compose.runtime.Immutable

/**
 * Immutable feed models with stable [key]s — LazyColumn reorders nothing
 * during streaming, so 120 Hz frames never rebuild unrelated rows (120 FPS
 * discipline: stable keys + @Immutable + no nested recomposition).
 */
sealed interface FeedItem {
    val key: String
}

@Immutable
data class UserMessage(
    override val key: String,
    val text: String,
    val attachmentNames: List<String> = emptyList(),
) : FeedItem

@Immutable
data class ToolCard(
    val id: String,
    val name: String,
    val inputJson: String,
    val status: AgentEvent.ToolCall.Status,
    val output: String? = null,
    val isError: Boolean = false,
    /** Wall-clock duration of the tool call once it finished (Phase B timeline). */
    val durationMs: Long? = null,
)

@Immutable
data class AssistantMessage(
    override val key: String,
    val text: String = "",
    val thinking: String = "",
    val thinkingExpanded: Boolean = false,
    val tools: List<ToolCard> = emptyList(),
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val costUsd: Double? = null,
    val done: Boolean = false,
) : FeedItem

@Immutable
data class ErrorCard(
    override val key: String,
    val code: String,
    val detail: String,
    val retryable: Boolean,
    /** Bumped per retry so the same failure renders as a fresh card. */
    val attempt: Int = 0,
) : FeedItem

/** Non-message rows: connection/stream phase rendered above the composer. */
@Immutable
data class StreamStatus(
    override val key: String = "stream-status",
    val phase: Phase,
    val detail: String? = null,
) : FeedItem {
    enum class Phase { BOOTING, STREAMING, IDLE, ERROR }
}

/** One assembled turn handed to an [ai.kubedroid.core.agentbridge.AgentEngine]. */
/**
 * Inline, recoverable workspace failure (device report): startup/engine
 * problems surface as a compact banner with Details + Retry instead of
 * crashing the process.
 */
@Immutable
data class WorkspaceError(
    val message: String,
    val detail: String,
    val retryable: Boolean = true,
)

data class OutgoingTurn(
    val text: String,
    val attachments: List<String> = emptyList(),
)

data class WorkspaceUiState(
    val items: List<FeedItem> = emptyList(),
    val engineLabel: String = "",
    val models: List<ModelRef> = emptyList(),
    val selectedModel: ModelRef? = null,
    val effort: String = "off",
    val planMode: Boolean = false,
    val freeModeOnly: Boolean = false,
    val streaming: Boolean = false,
    val sheet: Sheet? = null,
    val shellOpen: Boolean = false,
    /** Phase C1: set when the active model hit a quota/rate limit. */
    val quotaHit: QuotaHit? = null,
    /** Auto-Fallback Order (Settings): switch+continue without asking. */
    val autoFallback: Boolean = false,
    val fallbackOrder: List<String> = emptyList(),
    /** P1.6-b2: calm cold-boot pill ("Starting OpenCode...") — never red. */
    val bootNote: String? = null,
) {
    enum class Sheet { MODELS, SLASH }

    val canSend: Boolean get() = !streaming

    /**
     * P2 B2 context ring: the LATEST usage token count the engine
     * reported (last assistant message). null until the first Usage
     * event — the ring hides rather than guessing.
     */
    val contextUsedTokens: Long?
        get() = items.lastOrNull { it is AssistantMessage }
            ?.let { (it as AssistantMessage).inputTokens?.toLong() }
}

/**
 * Mid-conversation quota event: the limit belongs to [failedModel] on
 * [failedProvider]; [candidates] are same-list alternatives to continue
 * the SAME conversation with (full history lives in the engine session).
 */
data class QuotaHit(
    val failedProvider: String,
    val failedModel: String,
    val candidates: List<ModelRef>,
)
