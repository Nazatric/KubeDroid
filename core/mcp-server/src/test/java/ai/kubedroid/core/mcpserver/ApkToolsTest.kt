package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.apksandbox.SandboxUiAgent
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Milestone 5 registry tests: all twelve `apk_*` tools exist, their JSON
 * schemas are well-formed, and handlers degrade to clean diagnostics on a
 * JVM (no engine, no agent, no Android runtime) — never a crash.
 */
class ApkToolsTest {

    private val registry = ApkTools(context = null).registry()

    private val expected = listOf(
        "apk_install",
        "apk_uninstall",
        "apk_list",
        "apk_launch",
        "apk_stop",
        "apk_snapshot",
        "apk_tap",
        "apk_swipe",
        "apk_type",
        "apk_key",
        "apk_screenshot",
        "apk_logcat",
    )

    @Test
    fun `registry exposes exactly the twelve apk tools`() {
        assertEquals(expected, registry.names())
        assertEquals(12, registry.size())
    }

    @Test
    fun `every tool has an object schema with a description`() {
        for (spec in registry.snapshot()) {
            val schema: JsonObject = spec.schema
            assertEquals("${spec.name} type", "object", schema["type"]?.jsonPrimitive?.content)
            assertNotNull("${spec.name} properties", schema["properties"])
            assertTrue("${spec.name} description", spec.description.isNotBlank())
        }
    }

    @Test
    fun `required fields match the documented contract`() {
        val byName = registry.snapshot().associateBy { it.name }
        fun required(name: String): List<String> =
            byName.getValue(name).schema["required"]?.jsonArray
                ?.map { it.jsonPrimitive.content }
                ?: emptyList()

        assertEquals(listOf("path"), required("apk_install"))
        assertEquals(listOf("package"), required("apk_uninstall"))
        assertEquals(listOf("package"), required("apk_launch"))
        assertEquals(listOf("package"), required("apk_stop"))
        assertEquals(listOf("x", "y"), required("apk_tap"))
        assertEquals(listOf("x1", "y1", "x2", "y2"), required("apk_swipe"))
        assertEquals(listOf("text"), required("apk_type"))
        assertEquals(listOf("keycode"), required("apk_key"))
        assertTrue(required("apk_snapshot").isEmpty())
        assertTrue(required("apk_list").isEmpty())
        assertTrue(required("apk_screenshot").isEmpty())
        assertTrue(required("apk_logcat").isEmpty())
    }

    @Test
    fun `missing required arguments are clean errors`() = runTest {
        val spec = registry.snapshot().first { it.name == "apk_tap" }
        val outcome = spec.handler(buildJsonObject { put("x", JsonPrimitive(10)) })
        val text = outcome as ToolOutcome.Text
        assertTrue(text.isError)
        assertEquals("apk_tap: missing required 'y'", text.text)
    }

    @Test
    fun `ui tools report the unregistered agent instead of crashing`() = runTest {
        assertFalse(SandboxUiAgent.registered)
        // apk_type needs its required arg to reach the agent guard; the
        // others take no arguments.
        val argsByName = mapOf(
            "apk_snapshot" to null,
            "apk_screenshot" to null,
            "apk_type" to buildJsonObject { put("text", JsonPrimitive("hello")) },
        )
        for ((name, args) in argsByName) {
            val outcome = registry.snapshot().first { it.name == name }.handler(args)
            val text = outcome as ToolOutcome.Text
            assertTrue("$name should be an error", text.isError)
            assertTrue(
                "$name should mention the agent, got: ${text.text}",
                "agent" in text.text || "sandbox" in text.text,
            )
        }
    }

    @Test
    fun `apk_list degrades cleanly when the engine is absent`() = runTest {
        val outcome = registry.snapshot().first { it.name == "apk_list" }.handler(null)
        val text = outcome as ToolOutcome.Text
        // Either "no APKs" (engine reachable, empty) or a diagnostic — never a throw.
        if (text.isError) {
            assertTrue(text.text.isNotBlank())
        } else {
            assertTrue("no APKs installed" in text.text || text.text.isNotBlank())
        }
    }
}

// ---------------------------------------------------- P2 tap contract

class ApkTapContractTest {

    private val registry = ApkTools(context = null).registry()

    @Test
    fun `apk tap exposes return screenshot defaulting to false`() {
        val schema = registry.snapshot().first { it.name == "apk_tap" }.schema
        val props = schema["properties"]!!.jsonObject
        val flag = props["return_screenshot"]!!.jsonObject
        assertEquals("boolean", flag["type"]!!.jsonPrimitive.content)
        assertEquals("false", flag["default"]!!.jsonPrimitive.content)
        // x/y stay required — the flag is opt-in.
        assertEquals(
            listOf("x", "y"),
            schema["required"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `apk tap broadcasts its coordinates on TapBus`() = runTest {
        val received = mutableListOf<ai.kubedroid.core.common.TapBus.TapEvent>()
        val collector = launch {
            ai.kubedroid.core.common.TapBus.events.collect { received += it }
        }
        runCurrent() // subscriber registered before the tap fires
        val spec = registry.snapshot().first { it.name == "apk_tap" }
        // JVM: no agent — the handler still validates and broadcasts
        // before the guard, which is exactly what the preview needs.
        spec.handler(
            buildJsonObject {
                put("x", 12)
                put("y", 34)
                put("return_screenshot", false)
            },
        )
        runCurrent()
        assertTrue(
            "expected a TapBus event for (12,34), got $received",
            received.any { it.x == 12 && it.y == 34 && it.source == "apk_tap" },
        )
        collector.cancel()
    }
}
