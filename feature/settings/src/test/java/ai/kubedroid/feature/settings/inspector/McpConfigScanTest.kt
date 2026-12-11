package ai.kubedroid.feature.settings.inspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpConfigScanTest {

    @Test
    fun `opencode remote entry becomes http transport with auth header`() {
        val text = """
            {"kubedroid":{"type":"remote","url":"http://127.0.0.1:8787/mcp",
             "headers":{"Authorization":"Bearer tok"}},
             "other":{"type":"remote","url":"http://a:1/mcp"}}
        """.trimIndent()
        val entries = McpConfigScan.parse(McpSource.OPENCODE, text)
        assertEquals(2, entries.size)
        assertEquals("kubedroid", entries[0].name)
        val k = entries[0].transport as McpTransport.Http
        assertEquals("http://127.0.0.1:8787/mcp", k.url)
        assertEquals("Authorization: Bearer tok", k.authHeader)
        val other = entries[1].transport as McpTransport.Http
        assertNull(other.authHeader)
    }

    @Test
    fun `claude stdio entry keeps command args and env`() {
        val text = """
            {"pkg":{"type":"stdio","command":"npx","args":["-y","pkg@1"],
             "env":{"API_KEY":"secret"}}}
        """.trimIndent()
        val entries = McpConfigScan.parse(McpSource.CLAUDE, text)
        assertEquals(1, entries.size)
        val t = entries[0].transport as McpTransport.Stdio
        assertEquals("npx", t.command)
        assertEquals(listOf("-y", "pkg@1"), t.args)
        assertEquals(mapOf("API_KEY" to "secret"), t.env)
    }

    @Test
    fun `local type without command is unsupported with reason`() {
        val entries = McpConfigScan.parse(McpSource.OPENCODE, """{"weird":{"type":"local"}}""")
        assertEquals(1, entries.size)
        val t = entries[0].transport as McpTransport.Unsupported
        assertTrue(t.reason.contains("type=local"))
    }

    @Test
    fun `garbage and empty objects scan to empty list`() {
        assertTrue(McpConfigScan.parse(McpSource.OPENCODE, "not json").isEmpty())
        assertTrue(McpConfigScan.parse(McpSource.CLAUDE, "{}").isEmpty())
        assertTrue(McpConfigScan.parse(McpSource.CLAUDE, "[]").isEmpty())
    }

    @Test
    fun `entries sort case-insensitively by name`() {
        val entries = McpConfigScan.parse(
            McpSource.CLAUDE,
            """{"Zeta":{"url":"http://z"},"alpha":{"command":"a"}}""",
        )
        assertEquals(listOf("alpha", "Zeta"), entries.map { it.name })
    }

    @Test
    fun `lowercase authorization header key is normalized`() {
        val entries = McpConfigScan.parse(
            McpSource.OPENCODE,
            """{"h":{"url":"http://x","headers":{"authorization":"Bearer abc"}}}""",
        )
        val t = entries[0].transport as McpTransport.Http
        assertEquals("Authorization: Bearer abc", t.authHeader)
    }
}
