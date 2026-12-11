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
    fun `promptBody carries agent model effort and escapes text`() {
        val model = ModelRef("anthropic", "sonnet", "Sonnet", false, null, true)
        val body = OpenCodeProtocol.promptBody(
            text = "hi \"there\"\nline2",
            model = model,
            effort = ReasoningEffort.HIGH,
            mode = AgentMode.PLAN,
        )
        val parsed = json.parseToJsonElement(body).jsonObject
        assertEquals("plan", parsed["agent"]?.toString()?.trim('"'))
        val parts = (parsed["parts"] as kotlinx.serialization.json.JsonArray)[0].jsonObject
        val text = (parts["text"] as kotlinx.serialization.json.JsonPrimitive).content
        assertEquals("hi \"there\"\nline2", text)
        val modelObj = parsed["model"]!!.jsonObject
        assertEquals("anthropic", modelObj["provider"]?.toString()?.trim('"'))
        assertEquals("sonnet", modelObj["id"]?.toString()?.trim('"'))
        assertEquals("high", parsed["effort"]?.toString()?.trim('"'))
    }

    @Test
    fun `promptBody omits model and effort defaults`() {
        val body = OpenCodeProtocol.promptBody("x", null, ReasoningEffort.OFF, AgentMode.BUILD)
        val parsed = json.parseToJsonElement(body).jsonObject
        assertFalse(parsed.containsKey("model"))
        assertFalse(parsed.containsKey("effort"))
        assertEquals("build", parsed["agent"]?.toString()?.trim('"'))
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
