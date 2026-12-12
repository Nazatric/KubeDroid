package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.agentbridge.FreeModelCatalog
import ai.kubedroid.core.agentbridge.ModelRef
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-4 + P0-6 contract 3a: picking an OpenCode Free model routes the
 * engine to OpenCode (and a Claude model to Claude Code), and the picked
 * model's Thinking levels are exposed through WorkspaceUiState for the
 * composer pill.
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
        return models.first()
    }

    @Test
    fun `picking an OpenCode Free model routes to OpenCode`() {
        val flint = freeFlint()
        assertEquals(EngineId.OPENCODE, WorkspaceViewModel.engineForModel(flint))
        // Unattributed non-anthropic providers also run on OpenCode.
        val deepseek = ModelRef(
            provider = "deepseek", id = "deepseek/v4", displayName = "DeepSeek",
            isFree = true, contextWindow = null, reasoning = false,
        )
        assertEquals(EngineId.OPENCODE, WorkspaceViewModel.engineForModel(deepseek))
        // Claude models route to the Claude Code engine.
        val claude = ModelRef(
            provider = "anthropic", id = "sonnet", displayName = "Claude Sonnet",
            isFree = false, contextWindow = null, reasoning = true,
            sourceEngine = EngineId.CLAUDE_CODE,
        )
        assertEquals(EngineId.CLAUDE_CODE, WorkspaceViewModel.engineForModel(claude))
        // Provider heuristic still catches unattributed anthropic models.
        val unattributedClaude = claude.copy(sourceEngine = null)
        assertEquals(EngineId.CLAUDE_CODE, WorkspaceViewModel.engineForModel(unattributedClaude))
    }

    @Test
    fun `picked free model exposes its thinking levels in WorkspaceUiState`() = runTest {
        val flint = freeFlint()
        val chat = ChatController(TestScope())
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
        // Next-level cycling stays inside the model's own ladder.
        assertEquals("low", FreeModelCatalog.nextLevel(levels, "off"))
    }

    @Test
    fun `claude models expose their thinking ladder too`() {
        val claude = ModelRef(
            provider = "anthropic", id = "sonnet", displayName = "Claude Sonnet",
            isFree = false, contextWindow = null, reasoning = true,
            sourceEngine = EngineId.CLAUDE_CODE,
        )
        val levels = FreeModelCatalog.thinkingLevels(claude)
        assertNotNull(levels)
        assertTrue(levels!!.size >= 2)
    }
}
