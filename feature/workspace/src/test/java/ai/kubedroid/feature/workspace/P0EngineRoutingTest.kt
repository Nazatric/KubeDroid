package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AgentEvent
import ai.kubedroid.core.agentbridge.AgentEngine
import ai.kubedroid.core.agentbridge.AuthSource
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.agentbridge.FreeModelCatalog
import ai.kubedroid.core.agentbridge.Health
import ai.kubedroid.core.agentbridge.ModelRef
import ai.kubedroid.core.agentbridge.ReasoningEffort
import ai.kubedroid.core.agentbridge.AgentMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-4 + P0-6 contract 3a + P1.2 (device video_1 01:57):
 * `ModelRef.engine` is NON-NULL and dispatch is strict — a prompt whose
 * selected model belongs to another engine is REFUSED (never routed to
 * the wrong engine), and the real switch-then-dispatch path delivers the
 * prompt to the OpenCode adapter.
 */
class P0EngineRoutingTest {

    private fun freeFlint(): ModelRef {
        val json = """
            {"models":[
              {"id":"z-ai/flint-1.1-free","name":"Flint 1.1 Free",
               "cost":{"text":{"input":{"price":0}}},
               "reasoning_options":[{"type":"effort",
                 "values":["off","low","medium","high","max"]}]}
            ]}
        """.trimIndent()
        val models = FreeModelCatalog.parse(json)
        assertEquals(1, models.size)
        val model = models.first()
        assertEquals(EngineId.OPENCODE, model.engine)
        assertEquals(AuthSource.FREE, model.authSource)
        return model
    }

    /** Minimal engine double that records what it was asked to send. */
    private class RecordingEngine(override val id: EngineId) : AgentEngine {
        val sentModels = mutableListOf<ModelRef?>()

        override suspend fun boot(): Result<Unit> = Result.success(Unit)
        override suspend fun listModels(): List<ModelRef> = emptyList()
        override suspend fun newSession(projectDir: String): String = "sid"
        override fun send(
            sessionId: String,
            text: String,
            model: ModelRef?,
            effort: ReasoningEffort?,
            mode: AgentMode,
            files: List<String>,
        ): Flow<AgentEvent> {
            sentModels += model
            return flowOf(AgentEvent.Started(sessionId))
        }

        override suspend fun abort(sessionId: String) {}
        override suspend fun resume(sessionId: String): String = sessionId
        override suspend fun health(): Health = Health.Up("test")
        override suspend fun shutdown() = Unit
    }

    @Test
    fun `every ModelRef carries a non-null engine and auth source`() {
        val flint = freeFlint()
        assertEquals(EngineId.OPENCODE, WorkspaceViewModel.engineForModel(flint))
        val deepseek = ModelRef(
            provider = "deepseek", id = "deepseek/v4", displayName = "DeepSeek",
            isFree = true, contextWindow = null, reasoning = false,
            engine = EngineId.OPENCODE,
        )
        assertEquals(EngineId.OPENCODE, WorkspaceViewModel.engineForModel(deepseek))
        assertEquals(AuthSource.FREE, deepseek.authSource)
        val claude = ModelRef(
            provider = "anthropic", id = "sonnet", displayName = "Claude Sonnet",
            isFree = false, contextWindow = null, reasoning = true,
            engine = EngineId.CLAUDE_CODE, authSource = AuthSource.ACCOUNT,
        )
        assertEquals(EngineId.CLAUDE_CODE, WorkspaceViewModel.engineForModel(claude))
        assertEquals(AuthSource.ACCOUNT, claude.authSource)
        val keyed = ModelRef(
            provider = "google", id = "gemini-2.5-flash", displayName = "Gemini 2.5 Flash",
            isFree = false, contextWindow = null, reasoning = false,
            engine = EngineId.OPENCODE, authSource = AuthSource.API_KEY,
            groupLabel = "Gemini (API)",
        )
        assertEquals(AuthSource.API_KEY, keyed.authSource)
        assertEquals("Gemini (API)", keyed.groupLabel)
    }

    @Test
    fun `wrong-engine dispatch is refused and the right engine receives the prompt`() = runTest {
        val deepseek = freeFlint().copy(
            provider = "deepseek",
            id = "deepseek-v4.1-flash-free",
            displayName = "DeepSeek V4.1 Flash Free",
        )
        // The controller must share THIS runTest scope — a fresh
        // TestScope() would own a different scheduler and
        // advanceUntilIdle() here would never run its jobs.
        val chat = ChatController(this)
        val claude = RecordingEngine(EngineId.CLAUDE_CODE)
        val opencode = RecordingEngine(EngineId.OPENCODE)

        // Start on CLAUDE_CODE with a Claude selection.
        val claudeModel = ModelRef(
            provider = "anthropic", id = "sonnet", displayName = "Claude Sonnet",
            isFree = false, contextWindow = null, reasoning = true,
            engine = EngineId.CLAUDE_CODE, authSource = AuthSource.ACCOUNT,
        )
        chat.attach(claude, "sid-claude")
        chat.selectModel(claudeModel)

        // Picking DeepSeek-free flips the selection… but while still
        // attached to Claude the STRICT guard refuses the send.
        chat.selectModel(deepseek)
        assertFalse(
            "a Claude-attached controller must refuse an OpenCode model",
            chat.send(OutgoingTurn("hello")),
        )
        assertTrue("refusal must be visible, not silent", claude.sentModels.isEmpty())
        val error = chat.state.value.items.filterIsInstance<ai.kubedroid.feature.workspace.ErrorCard>().lastOrNull()
        assertNotNull("engine mismatch must land as an ErrorCard", error)
        assertEquals("engine_mismatch", error?.code)

        // The VM's switch-then-commit (onModelPicked) attaches the model's
        // engine BEFORE committing — the prompt then reaches OpenCode.
        chat.attach(opencode, "sid-opencode")
        assertTrue(chat.send(OutgoingTurn("hello")))
        // startTurn dispatches on the controller scope — let it run.
        advanceUntilIdle()
        assertEquals(listOf<ModelRef?>(deepseek), opencode.sentModels)
        assertTrue("Claude must never see the OpenCode turn", claude.sentModels.isEmpty())
    }

    @Test
    fun `picked free model exposes its thinking levels in WorkspaceUiState`() = runTest {
        val flint = freeFlint()
        val chat = ChatController(this)
        chat.selectModel(flint)

        val selected = chat.state.value.selectedModel
        assertNotNull("picker selection must land in WorkspaceUiState", selected)
        assertEquals(flint, selected)

        val levels = FreeModelCatalog.thinkingLevels(selected!!)
        assertNotNull(
            "Flint's declared ladder must reach the composer pill",
            levels,
        )
        assertTrue(
            "pill requires >= 2 levels, got $levels",
            levels!!.size >= 2,
        )
        assertEquals(listOf("off", "low", "medium", "high", "max"), levels)
        assertEquals("low", FreeModelCatalog.nextLevel(levels, "off"))
    }

    @Test
    fun `claude models expose their thinking ladder too`() {
        val claude = ModelRef(
            provider = "anthropic", id = "sonnet", displayName = "Claude Sonnet",
            isFree = false, contextWindow = null, reasoning = true,
            engine = EngineId.CLAUDE_CODE, authSource = AuthSource.ACCOUNT,
        )
        val levels = FreeModelCatalog.thinkingLevels(claude)
        assertNotNull(levels)
        assertTrue(levels!!.size >= 2)
    }

    @Test
    fun `P15b2 heal handler queues the turn and renders ZERO mismatch cards`() = runTest {
        val chat = ChatController(this)
        val claude = RecordingEngine(EngineId.CLAUDE_CODE)
        val foreign = ModelRef(
            provider = "deepseek", id = "deepseek/v4.1", displayName = "DeepSeek V4.1 Flash",
            isFree = false, contextWindow = null, reasoning = true,
            engine = EngineId.OPENCODE, authSource = AuthSource.API_KEY,
        )
        chat.attach(claude, "sid-claude")
        chat.selectModel(foreign)

        val healed = mutableListOf<ModelRef>()
        chat.onEngineMismatch = { healed += it }

        assertFalse(
            "mismatched send must not dispatch",
            chat.send(ai.kubedroid.feature.workspace.OutgoingTurn("hello")),
        )
        assertEquals(listOf(foreign), healed)
        assertTrue(
            "transparent heal = no engine_mismatch cards",
            chat.state.value.items.none { it is ErrorCard },
        )
        assertTrue("Claude must never see the turn", claude.sentModels.isEmpty())

        // A second tap heals again — still zero stacked cards.
        assertFalse(chat.send(ai.kubedroid.feature.workspace.OutgoingTurn("again")))
        assertEquals(2, healed.size)
        assertEquals(0, chat.state.value.items.count { it is ErrorCard })
    }

    @Test
    fun `P15b2 repeated failures of one code never stack duplicate cards`() = runTest {
        val chat = ChatController(this)
        chat.attach(RecordingEngine(EngineId.OPENCODE), "sid-opencode")
        chat.onEvent(AgentEvent.Failed(code = "opencode_boot", detail = "first", retryable = true))
        chat.onEvent(AgentEvent.Failed(code = "opencode_boot", detail = "second", retryable = true))
        chat.onEvent(AgentEvent.Failed(code = "prompt_http_500", detail = "other", retryable = true))

        val cards = chat.state.value.items.filterIsInstance<ErrorCard>()
        assertEquals(
            "same-code collapses to one + a distinct code adds one: $cards",
            2,
            cards.size,
        )
        assertEquals("prompt_http_500", cards.last().code)
    }
}
