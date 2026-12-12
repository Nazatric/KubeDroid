package ai.kubedroid.core.agentbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase C1: the free no-login catalog parser (rotating upstream shape
 * must degrade, never crash) and the Thinking-pill contract
 * (levels come from model metadata, never a hardcoded ladder).
 */
class FreeModelCatalogTest {

    @Test
    fun `free entries parse with price zero context and efforts`() {
        val json = """
            {"data":[
              {"id":"deepseek/deepseek-v4-flash","name":"DeepSeek V4.1 Flash Free",
               "provider":"deepseek",
               "cost":{"text":{"input":{"price":0}}},
               "limit":{"context":1017000},
               "capabilities":{"reasoning":{"supported":true,"effort":["low","medium","high"]}}}
            ]}
        """.trimIndent()
        val models = FreeModelCatalog.parse(json)
        assertEquals(1, models.size)
        val model = models[0]
        assertEquals("deepseek/deepseek-v4-flash", model.id)
        assertEquals("DeepSeek V4.1 Flash Free", model.displayName)
        assertEquals("deepseek", model.provider)
        assertTrue(model.isFree)
        assertEquals(1_017_000L, model.contextWindow)
        assertTrue(model.reasoning)
        assertEquals(listOf("low", "medium", "high"), model.reasoningEfforts)
    }

    @Test
    fun `paid entries are excluded from the free catalog`() {
        val json = """
            {"data":[
              {"id":"vendor/paid","cost":{"text":{"input":{"price":3.0}}}},
              {"id":"vendor/free","cost":{"text":{"input":{"price":"0"}}}}
            ]}
        """.trimIndent()
        val models = FreeModelCatalog.parse(json)
        assertEquals(1, models.size)
        assertEquals("vendor/free", models[0].id)
    }

    @Test
    fun `entries without a provable price of zero are skipped`() {
        val json = """{"data":[{"id":"vendor/mystery"}]}"""
        assertEquals(0, FreeModelCatalog.parse(json).size)
    }

    @Test
    fun `malformed json degrades to empty list`() {
        assertEquals(0, FreeModelCatalog.parse("not json at all").size)
        assertEquals(0, FreeModelCatalog.parse("{}").size)
    }

    @Test
    fun `reasoning options array feeds the thinking ladder`() {
        val json = """
            {"models":[
              {"id":"x/y","cost":{"text":{"input":{"price":0}}},
               "reasoning_options":[{"type":"effort","values":["off","low","medium","high"]}]}
            ]}
        """.trimIndent()
        val models = FreeModelCatalog.parse(json)
        assertEquals(1, models.size)
        // no explicit supported flag, no reasoning node -> reasoning false…
        assertFalse(models[0].reasoning)
        // …BUT the declared reasoning_options ladder must still surface:
        // P0-6 — dropping it here is how the Thinking pill vanished.
        assertEquals(
            listOf("off", "low", "medium", "high"),
            FreeModelCatalog.thinkingLevels(models[0]),
        )
    }

    @Test
    fun `thinking levels honour metadata over the generic ladder`() {
        val declared = ModelRef(
            provider = "p", id = "p/m", displayName = "M",
            isFree = false, contextWindow = null, reasoning = true,
            reasoningEfforts = listOf("low", "high"),
            engine = EngineId.OPENCODE,
        )
        assertEquals(listOf("low", "high"), FreeModelCatalog.thinkingLevels(declared))

        val generic = declared.copy(reasoningEfforts = emptyList())
        assertEquals(
            listOf("off", "low", "medium", "high", "max"),
            FreeModelCatalog.thinkingLevels(generic),
        )

        // No reasoning flag AND no declared ladder -> hidden entirely.
        val noReasoning = declared.copy(reasoning = false, reasoningEfforts = emptyList())
        assertNull(FreeModelCatalog.thinkingLevels(noReasoning))
    }

    @Test
    fun `next level wraps within the model's own ladder`() {
        val levels = listOf("low", "medium", "high")
        assertEquals("medium", FreeModelCatalog.nextLevel(levels, "low"))
        assertEquals("low", FreeModelCatalog.nextLevel(levels, "high"))
        // unknown current -> starts at the first declared level
        assertEquals("low", FreeModelCatalog.nextLevel(levels, "off"))
        assertEquals("off", FreeModelCatalog.nextLevel(listOf("off"), "off"))
    }
}
