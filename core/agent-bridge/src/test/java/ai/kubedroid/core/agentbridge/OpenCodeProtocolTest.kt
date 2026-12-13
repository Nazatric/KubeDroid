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

    private fun json(body: String = "{}", status: Int = 200) =
        HttpResult(status, body, "application/json")

    private val spaHtml =
        HttpResult(200, "<!DOCTYPE html><html><head></head><body>opencode</body></html>", "text/html")

    @Test
    fun `SPA 200 text-html can never win the prefix probe`() {
        // Device (711aba4): the Web-UI SPA answered 200 HTML on the
        // unprefixed route, pickPrefix cached "", POST /session -> 405.
        // /api answers JSON FIRST — the HTML fallback loses.
        assertEquals("/api", OpenCodeProtocol.pickPrefix(spaHtml, json()))
        // HTML on BOTH sides -> null: retry, then fail honestly — never
        // cache a prefix that would 405 later.
        assertNull(OpenCodeProtocol.pickPrefix(spaHtml, spaHtml))
        assertNull(OpenCodeProtocol.pickPrefix(spaHtml, HttpResult(404, "nf", "text/plain")))
        // Explicit non-JSON content type is rejected even with a
        // JSON-looking body.
        assertNull(
            OpenCodeProtocol.pickPrefix(
                HttpResult(200, "{\"oops\":1}", "text/html"),
                null,
            ),
        )
    }

    @Test
    fun `pickPrefix prefers the api prefix when both answer JSON`() {
        // /api is probed FIRST — a JSON answer there always wins.
        assertEquals("/api", OpenCodeProtocol.pickPrefix(json(), json()))
        // Unprefixed only wins when /api failed: 204 counts as answered,
        // a 4xx with a JSON body does not.
        assertEquals("", OpenCodeProtocol.pickPrefix(json(status = 204), HttpResult(500, "", "")))
        assertEquals("", OpenCodeProtocol.pickPrefix(json(), HttpResult(404, "nf", "text/plain")))
    }

    @Test
    fun `pickPrefix falls back to api prefix and reports null when both fail`() {
        assertEquals("/api", OpenCodeProtocol.pickPrefix(HttpResult(404, "nf", "text/plain"), json()))
        assertNull(OpenCodeProtocol.pickPrefix(HttpResult(404, "nf", "text/plain"), HttpResult(404, "nf", "text/plain")))
        assertNull(OpenCodeProtocol.pickPrefix(null, null))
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

    @Test
    fun `promptBody carries real FileAttachment parts for vision models`() {
        // P2 B2: openapi@v2.5.1 PromptInput.FileAttachment {uri, name}
        // — staged local paths become server-side file: URLs.
        val body = OpenCodeProtocol.promptBody(
            "what is in this image?",
            listOf("/data/user/0/ai.kubedroid/files/photo.png"),
        )
        assertTrue(body.contains("\"text\":\"what is in this image?\""))
        assertTrue(
            body.contains(
                "\"uri\":\"file:///data/user/0/ai.kubedroid/files/photo.png\"",
            ),
        )
        assertTrue(body.contains("\"name\":\"photo.png\""))
        assertTrue(body.startsWith("{") && body.endsWith("}"))
        // Text-only prompts stay exactly the slim v2.5.1 shape.
        assertEquals("{\"text\":\"hi\"}", OpenCodeProtocol.promptBody("hi"))
    }
}
