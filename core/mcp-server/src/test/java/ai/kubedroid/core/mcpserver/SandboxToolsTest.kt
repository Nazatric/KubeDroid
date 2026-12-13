package ai.kubedroid.core.mcpserver

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SandboxToolsTest {

    // ------------------------------------------------------------- GuiInput

    @Test
    fun `move builds a single mousemove argv`() {
        val steps = GuiInput.steps(
            buildJsonObject { put("action", "move"); put("x", 10); put("y", 20) },
        )
        assertEquals(listOf(listOf("xdotool", "mousemove", "10", "20")), steps)
    }

    @Test
    fun `rightclick and dblclick use the right button and repeat`() {
        val right = GuiInput.steps(
            buildJsonObject { put("action", "rightclick"); put("x", 1); put("y", 2) },
        )
        assertEquals("3", right.single().last())

        val dbl = GuiInput.steps(
            buildJsonObject { put("action", "dblclick"); put("x", 1); put("y", 2) },
        )
        assertEquals(2, dbl.size)
        assertTrue(dbl[1].contains("--repeat"))
        assertTrue(dbl[1].contains("2"))
    }

    @Test
    fun `drag expands to mousedown move mouseup`() {
        val steps = GuiInput.steps(
            buildJsonObject {
                put("action", "drag"); put("x", 0); put("y", 0)
                put("to_x", 50); put("to_y", 60)
            },
        )
        assertEquals(4, steps.size)
        assertEquals("mousedown", steps[1][1])
        assertEquals(listOf("xdotool", "mousemove", "50", "60"), steps[2])
        assertEquals("mouseup", steps[3][1])
    }

    @Test
    fun `type keeps hostile text inside one argv slot`() {
        val evil = "hello; rm -rf / # \$(reboot)"
        val steps = GuiInput.steps(
            buildJsonObject { put("action", "type"); put("text", evil) },
        )
        val argv = steps.single()
        assertEquals(listOf("xdotool", "type", "--clearmodifiers", "--delay", "25", evil), argv)
        // Exactly one element carries the payload — no shell to escape from.
        assertEquals(6, argv.size)
    }

    @Test
    fun `key validates combos and rejects separators`() {
        val ok = GuiInput.steps(
            buildJsonObject { put("action", "key"); put("keys", "ctrl+shift+t") },
        )
        assertEquals(listOf("xdotool", "key", "--clearmodifiers", "ctrl+shift+t"), ok.single())

        for (bad in listOf("ctrl+c; reboot", "a b", "key$(x)", "")) {
            try {
                GuiInput.steps(buildJsonObject { put("action", "key"); put("keys", bad) })
                fail("expected rejection for keys='$bad'")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun `missing coordinates and unknown actions are rejected`() {
        try {
            GuiInput.steps(buildJsonObject { put("action", "move") })
            fail("move without x/y must be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        try {
            GuiInput.steps(buildJsonObject { put("action", "teleport") })
            fail("unknown action must be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // ------------------------------------------------------- status parsing

    @Test
    fun `parse measurements reads key value lines`() {
        val out = """
            uptime=12345.67
            disk=2.1G/38G (6%)
            xvfb=yes
            skills=4
            mcp_opencode=3
            mcp_claude=2
        """.trimIndent()
        val map = SandboxTools.parseMeasurements(out)
        assertEquals("12345.67", map["uptime"])
        assertEquals("2.1G/38G (6%)", map["disk"])
        assertEquals("yes", map["xvfb"])
        assertEquals("4", map["skills"])
        assertEquals("3", map["mcp_opencode"])
        assertEquals("2", map["mcp_claude"])
    }

    @Test
    fun `status report renders honest json`() {
        val json = SandboxStatusReport.render(
            engine = "PRoot",
            uptimeSeconds = 61.5,
            disk = "2.1G/38G (6%)",
            xvfb = true,
            skillCount = 4,
            mcpOpenCodeCount = 3,
            mcpClaudeCount = 2,
        )
        val parsed = Json.parseToJsonElement(json).jsonObject
        assertEquals("PRoot", parsed["engine"]!!.jsonPrimitive.content)
        assertEquals(61.5, parsed["uptime_seconds"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("true", parsed["xvfb_running"]!!.jsonPrimitive.content)
        assertEquals("4", parsed["skills_discovered"]!!.jsonPrimitive.content)

        val empty = SandboxStatusReport.render(
            engine = null,
            uptimeSeconds = null,
            disk = null,
            xvfb = false,
            skillCount = null,
            mcpOpenCodeCount = null,
            mcpClaudeCount = null,
        )
        assertTrue(empty.contains("not bootstrapped"))
    }
}

// ---------------------------------------------------- P2 input contract

class SandboxToolsInputContractTest {

    private val registry = SandboxTools(
        paths = ai.kubedroid.core.sandbox.SandboxPaths(
            root = java.io.File("/tmp/p2/root"),
            rootfs = java.io.File("/tmp/p2/rootfs"),
            downloads = java.io.File("/tmp/p2/downloads"),
            shrootLibrary = java.io.File("/tmp/p2/shroot"),
            runtimeLib = java.io.File("/tmp/p2/runtime"),
            tmp = java.io.File("/tmp/p2/tmp"),
            nativeLibDir = java.io.File("/tmp/p2/native"),
        ),
        engineProvider = { null },
        desktopAlive = { false },
    ).registry()

    @Test
    fun `linux gui input exposes return screenshot defaulting to false`() {
        val schema = registry.snapshot().first { it.name == "linux_gui_input" }.schema
        val props = schema["properties"]!!.jsonObject
        val flag = props["return_screenshot"]!!.jsonObject
        assertEquals("boolean", flag["type"]!!.jsonPrimitive.content)
        assertEquals(
            "false",
            flag["default"]!!.jsonPrimitive.content,
        )
    }
}
