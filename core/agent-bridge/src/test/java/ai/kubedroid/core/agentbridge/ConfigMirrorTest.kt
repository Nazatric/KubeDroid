package ai.kubedroid.core.agentbridge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigMirrorTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `putPath preserves sibling keys at every level`() {
        val root = json.parseToJsonElement(
            """{"mcp":{"other":{"type":"http","url":"http://x"}},"model":"sonnet"}""",
        ).jsonObject
        val merged = ConfigMirror.putPath(
            root,
            listOf("mcp", "kubedroid"),
            ConfigMirror.opencodeMcpEntry("http://127.0.0.1:8787/mcp", "tok"),
        )
        assertEquals("sonnet", merged["model"]?.toString()?.trim('"'))
        val mcp = merged["mcp"]!!.jsonObject
        assertTrue("other must survive", mcp.containsKey("other"))
        val ours = mcp["kubedroid"]!!.jsonObject
        assertEquals("remote", ours["type"]?.toString()?.trim('"'))
        assertEquals("http://127.0.0.1:8787/mcp", ours["url"]?.toString()?.trim('"'))
    }

    @Test
    fun `putPath creates missing intermediate objects`() {
        val merged = ConfigMirror.putPath(JsonObject(emptyMap()), listOf("a", "b"), JsonObject(mapOf("k" to json.parseToJsonElement("1"))))
        assertTrue(merged.containsKey("a"))
        assertEquals("1", merged["a"]!!.jsonObject["b"]!!.jsonObject["k"]?.toString())
    }

    @Test
    fun `putPath replaces only the exact leaf`() {
        val root = json.parseToJsonElement("""{"mcp":{"kubedroid":{"type":"remote","stale":true}}}""").jsonObject
        val merged = ConfigMirror.putPath(root, listOf("mcp", "kubedroid"), ConfigMirror.opencodeMcpEntry("u", "t"))
        val ours = merged["mcp"]!!.jsonObject["kubedroid"]!!.jsonObject
        assertFalse("stale leaf must be replaced", ours.containsKey("stale"))
    }

    @Test
    fun `mcp entries carry bearer headers in engine-specific shapes`() {
        val opencode = ConfigMirror.opencodeMcpEntry("http://h/mcp", "secret")
        assertEquals("remote", opencode["type"]?.toString()?.trim('"'))
        val claude = ConfigMirror.claudeMcpEntry("http://h/mcp", "secret")
        assertEquals("http", claude["type"]?.toString()?.trim('"'))
        val headers = claude["headers"]!!.jsonObject
        assertEquals("Bearer secret", headers["Authorization"]?.toString()?.trim('"'))
    }

    @Test
    fun `parseOrEmpty survives corrupt and null input`() {
        assertTrue(ConfigMirror.parseOrEmpty(null, json).isEmpty())
        assertTrue(ConfigMirror.parseOrEmpty("{not json", json).isEmpty())
        assertFalse(ConfigMirror.parseOrEmpty("""{"a":1}""", json).isEmpty())
    }
}
