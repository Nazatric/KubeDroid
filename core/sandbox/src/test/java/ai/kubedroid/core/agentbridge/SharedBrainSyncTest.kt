package ai.kubedroid.core.agentbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedBrainSyncTest {

    @Test
    fun `skills script targets the canonical dir and all three symlinks`() {
        val script = SharedBrainSync.skillsScript()
        assertTrue(script.contains("shared=\"/root/.sandbox-shared/skills\""))
        for (link in listOf(
            "/root/.agents/skills",
            "/root/.config/opencode/skills",
            "/root/.claude/skills",
        )) {
            assertTrue("missing $link", script.contains(link))
        }
        // Real dirs merge no-clobber before repointing — never destroy skills.
        assertTrue(script.contains("cp -an"))
        assertTrue(script.contains(SharedBrainSync.SKILLS_MARKER))
        // No host storage (jail).
        assertFalse(script.contains("/sdcard"))
        assertFalse(script.contains("/storage/emulated"))
    }

    @Test
    fun `brain script merges both configs with jq and guards corruption`() {
        val script = SharedBrainSync.brainScript()
        // Our subtree only; deep-merge; both directions of mirroring.
        assertTrue(script.contains("KUBE_MCP_OC"))
        assertTrue(script.contains("KUBE_MCP_CL"))
        assertTrue(script.contains("--argjson mine"))
        assertTrue(script.contains(".mcp = ((.mcp // {}) +"))
        assertTrue(script.contains(".mcpServers = (("))
        assertTrue(script.contains(SharedBrainSync.CORRUPT_OPENCODE))
        assertTrue(script.contains(SharedBrainSync.CORRUPT_CLAUDE))
        assertTrue(script.contains(SharedBrainSync.BRAIN_MARKER))
        // Never deletes existing entries: mirror adds only absent keys.
        assertTrue(script.contains("== null)"))
        // No host storage (jail).
        assertFalse(script.contains("/sdcard"))
    }

    @Test
    fun `payloads carry the kubedroid entry only when url and token exist`() {
        val full = SharedBrainSync.opencodeMcpPayload("http://127.0.0.1:8787/mcp", "tok")
        assertTrue(full.contains("\"kubedroid\""))
        assertTrue(full.contains("\"remote\""))
        assertTrue(full.contains("http://127.0.0.1:8787/mcp"))
        assertTrue(full.contains("Bearer tok"))

        val claude = SharedBrainSync.claudeMcpPayload("http://127.0.0.1:8787/mcp", "tok")
        assertTrue(claude.contains("\"http\""))

        // Server not running → empty entry, still a valid payload.
        val empty = SharedBrainSync.opencodeMcpPayload(null, null)
        assertEquals("{\"kubedroid\":{}}", empty)
    }
}
