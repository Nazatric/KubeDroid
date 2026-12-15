package ai.kubedroid.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device item 5 gate — Agents & CLIs must probe the REAL install
 * locations: `/root/.opencode/bin` (pinned opencode v2.5.1),
 * `/usr/local/bin`, `~/.local/bin` — not just the default PATH.
 */
class CliVersionProbeTest {

    @Test
    fun `script exports the real cli paths before probing`() {
        val script = cliVersionScript()
        assertTrue(script.contains("/root/.opencode/bin"))
        assertTrue(script.contains("/usr/local/bin"))
        assertTrue(script.contains("/root/.local/bin"))
        assertTrue("PATH must be extended, not replaced", script.contains("\$PATH"))
        assertTrue("opencode probed", script.contains("opencode"))
        assertTrue("claude probed", script.contains("claude"))
        assertTrue("codex probed", script.contains("codex"))
        assertTrue("agy probed", script.contains("agy"))
        assertTrue("command -v gate", script.contains("command -v"))
    }

    @Test
    fun `parser reads versions and drops missing clis`() {
        val output = """
            opencode=2.5.1
            claude=1.0.30 (Claude Code)
            codex=found
            agy=missing
        """.trimIndent()
        val map = parseCliVersions(output)
        assertEquals("2.5.1", map["opencode"])
        assertEquals("1.0.30 (Claude Code)", map["claude"])
        assertEquals("found", map["codex"])
        assertTrue("missing must be dropped", "agy" !in map)
    }

    @Test
    fun `parser tolerates noise around the key value lines`() {
        val output = """
            some banner line
            opencode=2.5.1
            =nope
            claude=missing
        """.trimIndent()
        val map = parseCliVersions(output)
        assertEquals(mapOf("opencode" to "2.5.1"), map)
    }
}
