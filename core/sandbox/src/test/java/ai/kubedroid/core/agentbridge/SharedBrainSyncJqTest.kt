package ai.kubedroid.core.agentbridge

import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * End-to-end contract: [SharedBrainSync.brainScript] executed with the
 * REAL jq writes the exact OpenCode v2.5.1 `mcp.servers` schema (the
 * shape `opencode mcp add` produces — pinned `add.ts` writes
 * `["mcp","servers",name]`), preserves foreign config keys, and retires
 * our stale flat `mcp.kubedroid` from previous app versions.
 *
 * Runs on the GitHub runner (jq preinstalled); skips loudly-not when jq
 * is absent rather than passing vacuously.
 */
class SharedBrainSyncJqTest {

    private fun jqAvailable(): Boolean = try {
        val probe = ProcessBuilder("jq", "--version")
            .redirectErrorStream(true)
            .start()
        probe.waitFor() == 0
    } catch (_: Exception) {
        false
    }

    @Test
    fun `brainScript writes the v2_5_1 remote mcp schema through real jq`() {
        assumeTrue("jq not on PATH — contract test cannot run", jqAvailable())

        val home = Files.createTempDirectory("kd-brain-home").toFile()
        try {
            val ocFile = File(home, ".config/opencode/opencode.json").apply {
                parentFile.mkdirs()
                // Legacy flat entry from an older app version (stale
                // token) + a foreign user server that must survive.
                writeText(
                    """{"mcp":{"legacy":{"type":"local","command":["x"]},""" +
                        """"kubedroid":{"type":"http","url":"http://STALE"}}}""",
                )
            }
            val clFile = File(home, ".claude/.mcp.json").apply {
                parentFile.mkdirs()
                writeText("""{"mcpServers":{"claudeOnly":{"type":"http","url":"https://c/mcp"}}}""")
            }

            val process = ProcessBuilder("bash", "-c", SharedBrainSync.brainScript())
                .apply {
                    environment()["HOME"] = home.absolutePath
                    environment()["KUBE_MCP_OC"] =
                        SharedBrainSync.opencodeMcpPayload("http://127.0.0.1:8787/mcp", "tok")
                    environment()["KUBE_MCP_CL"] =
                        SharedBrainSync.claudeMcpPayload("http://127.0.0.1:8787/mcp", "tok")
                }
                .start()
            val output = process.inputStream.bufferedReader().readText()
            val stderr = process.errorStream.bufferedReader().readText()
            val exit = process.waitFor()
            assertEquals("jq script failed: $output $stderr", 0, exit)
            assertTrue("missing marker in: $output", SharedBrainSync.BRAIN_MARKER in output)

            val ocMcp = Json.parseToJsonElement(ocFile.readText()).jsonObject
                .getValue("mcp").jsonObject
            val servers = ocMcp.getValue("servers").jsonObject

            // Exact RemoteConfig contract — no unknown fields, none missing.
            val entry = servers.getValue("kubedroid").jsonObject
            assertEquals(setOf("type", "url", "headers", "oauth"), entry.keys)
            assertEquals("remote", entry.primitive("type"))
            assertEquals("http://127.0.0.1:8787/mcp", entry.primitive("url"))
            assertEquals("false", entry.primitive("oauth"))
            val headers = entry.getValue("headers").jsonObject
            assertEquals("Bearer tok", headers.primitive("Authorization"))

            // Our stale flat key is retired; foreign keys survive.
            assertFalse(ocMcp.containsKey("kubedroid"))
            assertTrue(ocMcp.containsKey("legacy"))

            // Bidirectional mirror under the NEW nested path: claudeOnly
            // arrives as a remote server, claude receives ours.
            assertEquals("remote", servers.getValue("claudeOnly").jsonObject.jsonPrimitiveValue("type"))
            val clMcp = Json.parseToJsonElement(clFile.readText()).jsonObject
                .getValue("mcpServers").jsonObject
            assertEquals("http", clMcp.getValue("kubedroid").jsonObject.jsonPrimitiveValue("type"))
            assertTrue(clMcp.containsKey("claudeOnly"))
        } finally {
            home.deleteRecursively()
        }
    }

    private fun JsonObject.primitive(key: String): String =
        (getValue(key) as JsonPrimitive).content

    private fun JsonObject.jsonPrimitiveValue(key: String): String = primitive(key)
}
