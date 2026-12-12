package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AgentEvent
import ai.kubedroid.core.agentbridge.ModelRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase C1 quota fallback: 429/quota failures surface the inline
 * "Switch & Continue" bar with same-list candidates; Auto-Fallback
 * Order switches the model automatically and continues the SAME
 * conversation (history lives in the engine session).
 */
class ChatControllerQuotaTest {

    private fun model(provider: String, id: String, free: Boolean = false) = ModelRef(
        provider = provider, id = id, displayName = id.substringAfterLast('/'),
        isFree = free, contextWindow = null, reasoning = false,
        engine = ai.kubedroid.core.agentbridge.EngineId.OPENCODE,
    )

    @Test
    fun `quota failure detection matches engine error shapes`() {
        assertTrue(isQuotaFailure("HTTP 429 Too Many Requests"))
        assertTrue(isQuotaFailure("rate_limit_error: slow down"))
        assertTrue(isQuotaFailure("You have exceeded your quota"))
        assertTrue(isQuotaFailure("RESOURCE_EXHAUSTED: resource exhausted"))
        assertTrue(isQuotaFailure("Rate limit exceeded"))
        assertFalse(isQuotaFailure("connection refused"))
        assertFalse(isQuotaFailure("syntax error in script"))
    }

    @Test
    fun `candidates exclude the failed model and prefer its provider`() {
        val current = model("anthropic", "claude-sonnet")
        val models = listOf(
            model("opencode-free", "deepseek/free", free = true),
            current,
            model("anthropic", "claude-haiku"),
            model("openai", "gpt-6"),
        )
        val candidates = quotaCandidates(models, current)
        assertEquals(3, candidates.size)
        assertFalse(candidates.any { it.id == current.id })
        assertEquals("anthropic", candidates.first().provider)
    }

    @Test
    fun `failed 429 event opens the quota bar with candidates`() {
        val chat = ChatController(CoroutineScope(Dispatchers.Unconfined))
        val current = model("anthropic", "claude-sonnet")
        chat.setModels(
            listOf(current, model("anthropic", "claude-haiku"), model("openai", "gpt-6")),
            current,
        )
        chat.onEvent(AgentEvent.Failed(code = "429", detail = "rate limit", retryable = true))
        val hit = chat.state.value.quotaHit
        assertNotNull("quota bar expected", hit)
        assertEquals("anthropic", hit!!.failedProvider)
        assertTrue(hit.candidates.isNotEmpty())
        assertFalse(hit.candidates.any { it.id == current.id })
    }

    @Test
    fun `non quota failures never open the bar`() {
        val chat = ChatController(CoroutineScope(Dispatchers.Unconfined))
        chat.setModels(listOf(model("p", "a"), model("p", "b")), model("p", "a"))
        chat.onEvent(AgentEvent.Failed(code = "ENOENT", detail = "no such file", retryable = true))
        assertNull(chat.state.value.quotaHit)
    }

    @Test
    fun `auto fallback switches model and clears the bar`() {
        val chat = ChatController(CoroutineScope(Dispatchers.Unconfined))
        val current = model("anthropic", "claude-sonnet")
        val backup = model("anthropic", "claude-haiku")
        chat.setModels(listOf(current, backup), current)
        chat.setAutoFallback(true, listOf("anthropic/claude-haiku"))
        chat.onEvent(AgentEvent.Failed(code = "429", detail = "quota exceeded", retryable = true))
        assertEquals("auto fallback must select the ordered model",
            backup.id, chat.state.value.selectedModel?.id)
        assertNull("bar clears after auto switch", chat.state.value.quotaHit)
    }

    @Test
    fun `auto fallback off keeps the bar for a manual switch`() {
        val chat = ChatController(CoroutineScope(Dispatchers.Unconfined))
        val current = model("anthropic", "claude-sonnet")
        chat.setModels(listOf(current, model("anthropic", "claude-haiku")), current)
        chat.setAutoFallback(false, emptyList())
        chat.onEvent(AgentEvent.Failed(code = "429", detail = "quota", retryable = true))
        assertNotNull(chat.state.value.quotaHit)
        assertEquals(current.id, chat.state.value.selectedModel?.id)
    }
}
