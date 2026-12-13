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
        // v2.5.1 shape: servers live under mcp.servers (opencode mcp add
        // writes ["mcp","servers",name]); our stale flat key is retired.
        assertTrue(script.contains(".mcp = (${'$'}rest +"))
        assertTrue(script.contains("{servers: (${'$'}osrv + ${'$'}mirrored + ${'$'}mine)}"))
        assertTrue(script.contains("del(.servers, .kubedroid)"))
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

    @Test
    fun `opencode entry matches the pinned v2_5_1 remote schema exactly`() {
        val entry = ConfigMirror.opencodeMcpEntry("http://127.0.0.1:8787/mcp", "tok")
        // RemoteConfig contract: type + url required, headers a string
        // map, oauth false (header-only auth) — nothing unknown, nothing
        // missing (pinned: packages/schema/src/mcp.ts @ v2.5.1).
        assertEquals(
            setOf("type", "url", "headers", "oauth"),
            entry.keys,
        )
        assertEquals("remote", entry["type"].toString().trim('"'))
        assertEquals("http://127.0.0.1:8787/mcp", entry["url"].toString().trim('"'))
        assertEquals("false", entry["oauth"].toString())
        val headers = entry["headers"].toString()
        assertTrue(headers.contains("Authorization"))
        assertTrue(headers.contains("Bearer tok"))
    }

    @Test
    fun `awaitSynced opens the spawn gate only for the matching live key`() =
        kotlinx.coroutines.runBlocking {
            val fresh = "http://127.0.0.1:9/mcp|tok-${System.nanoTime()}"
            // Never marked → the bounded wait gives up (tab must not hang).
            assertFalse(SharedBrainSync.awaitSynced(fresh, 50))
            SharedBrainSync.markSynced(fresh)
            assertTrue(SharedBrainSync.awaitSynced(fresh, 50))
            // A stale key from another boot stays closed.
            assertFalse(SharedBrainSync.awaitSynced("http://old|oldtok", 50))
        }
}
