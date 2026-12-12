package ai.kubedroid.core.agentbridge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeProtocolTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `pickPrefix prefers the unprefixed endpoint when both answer`() {
        assertEquals("", OpenCodeProtocol.pickPrefix(200, 200))
        assertEquals("", OpenCodeProtocol.pickPrefix(204, 500))
    }

    @Test
    fun `pickPrefix falls back to api prefix and reports null when both fail`() {
        assertEquals("/api", OpenCodeProtocol.pickPrefix(404, 200))
        assertNull(OpenCodeProtocol.pickPrefix(404, 404))
        assertNull(OpenCodeProtocol.pickPrefix(0, 0))
    }

    @Test
    fun `basic auth uses opencode username`() {
        // "opencode:" base64 = "b3BlbmNvZGU6"
        assertEquals("Basic b3BlbmNvZGU6", OpenCodeProtocol.basicAuth(""))
        assertTrue(OpenCodeProtocol.authHeaders("pw").getValue("Authorization").startsWith("Basic "))
    }

    @Test
    fun `isFree matches the upstream rule exactly`() {
        val free = json.parseToJsonElement("""[{"input":0,"output":0}]""")
        val paid = json.parseToJsonElement("""[{"input":3,"output":15}]""")
        val mixed = json.parseToJsonElement("""[{"input":0},{"input":5}]""")
        val empty = json.parseToJsonElement("[]")
        val stringInput = json.parseToJsonElement("""[{"input":"0"}]""")
        assertTrue(OpenCodeProtocol.isFree(free))
        assertFalse(OpenCodeProtocol.isFree(paid))
        assertFalse(OpenCodeProtocol.isFree(mixed))
        assertFalse(OpenCodeProtocol.isFree(empty))
        assertFalse(OpenCodeProtocol.isFree(stringInput))
        assertFalse(OpenCodeProtocol.isFree(null))
    }

    @Test
    fun `prompt body is strict text-only and escapes text`() {
        // OpenCode v2.5.1 PromptInput: additionalProperties:false — a legacy
        // parts/agent/model/effort key would400 on device.
        val body = OpenCodeProtocol.promptBody("hi \"there\"\nline2")
        val parsed = json.parseToJsonElement(body).jsonObject
        assertEquals(setOf("text"), parsed.keys)
        assertEquals(
            "hi \"there\"\nline2",
            (parsed["text"] as kotlinx.serialization.json.JsonPrimitive).content,
        )
        // Exact wire shape — the contract test for the live openapi.json.
        assertEquals("{\"text\":\"hi \\\"there\\\"\\nline2\"}", body)
    }

    @Test
    fun `agent body maps build and plan`() {
        assertEquals("{\"agent\":\"build\"}", OpenCodeProtocol.agentBody(AgentMode.BUILD))
        assertEquals("{\"agent\":\"plan\"}", OpenCodeProtocol.agentBody(AgentMode.PLAN))
    }

    @Test
    fun `model body uses providerID id and variant for effort`() {
        val model = ModelRef("anthropic", "sonnet", "Sonnet", false, null, true, engine = EngineId.CLAUDE_CODE)
        // Strict Model.Ref: {providerID, id, variant?} — never {provider,id}
        // and never modelID.
        assertEquals(
            "{\"model\":{\"providerID\":\"anthropic\",\"id\":\"sonnet\"}}",
            OpenCodeProtocol.modelBody(model, null),
        )
        assertEquals(
            "{\"model\":{\"providerID\":\"anthropic\",\"id\":\"sonnet\"," +
                "\"variant\":\"high\"}}",
            OpenCodeProtocol.modelBody(model, ReasoningEffort.HIGH),
        )
        // OFF effort never becomes a variant.
        assertEquals(
            "{\"model\":{\"providerID\":\"anthropic\",\"id\":\"sonnet\"}}",
            OpenCodeProtocol.modelBody(model, ReasoningEffort.OFF),
        )
    }

    @Test
    fun `parseModels handles config-provider shape with free badges and sorting`() {
        val root = json.parseToJsonElement(
            """
            {"providers":{
              "openai":{"models":{"gpt-x":{"name":"GPT X","cost":[{"input":1}]}}},
              "free-lab":{"models":{"lite":{"name":"Lite","cost":[{"input":0}]}}}
            }}
            """.trimIndent(),
        )
        val models = OpenCodeProtocol.parseModels(root)
        assertEquals(2, models.size)
        val lite = models.first { it.id == "lite" }
        assertTrue(lite.isFree)
        assertEquals("free-lab", lite.provider)
        assertFalse(models.first { it.id == "gpt-x" }.isFree)
        // Deterministic order: provider then display name.
        assertEquals(models.sortedWith(compareBy({ it.provider }, { it.displayName })), models)
    }

    @Test
    fun `parseModels handles array provider shape`() {
        val root = json.parseToJsonElement(
            """{"providers":[{"id":"anthropic","models":[{"id":"sonnet","name":"Sonnet","cost":[{"input":0}]}]}]}""",
        )
        val models = OpenCodeProtocol.parseModels(root)
        assertEquals(1, models.size)
        assertEquals("anthropic", models[0].provider)
        assertTrue(models[0].isFree)
    }

    @Test
    fun `jsonString escapes control and quote characters`() {
        assertEquals("\"a\\\"b\"", OpenCodeProtocol.jsonString("a\"b"))
        assertEquals("\"line\\n\"", OpenCodeProtocol.jsonString("line\n"))
        assertEquals("\"tab\\t\"", OpenCodeProtocol.jsonString("tab\t"))
        val nul = "\\u0000"
        val nulChar = String(charArrayOf(0.toChar()))
        assertEquals("\"$nul\"", OpenCodeProtocol.jsonString(nulChar))
    }
}
