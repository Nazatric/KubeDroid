package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.common.TapBus
import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.DesktopCapture
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.execCapture
import ai.kubedroid.core.sandbox.SandboxCommand
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * The three real M4 tools. Everything runs inside the Linux container
 * through [ContainerRunner]; argv-style execs (xdotool) never touch a
 * shell, and shell scripts only reference environment variables — config
 * values can never become code.
 */
class SandboxTools(
    private val paths: SandboxPaths,
    private val engineProvider: () -> EngineChoice?,
    private val desktopAlive: () -> Boolean,
    private val runningApks: () -> List<String> = { emptyList() },
) {

    private val runner by lazy { ContainerRunner(paths) }

    fun registry(): ToolRegistry = ToolRegistry()
        .register(screenshotTool())
        .register(inputTool())
        .register(statusTool())

    // ------------------------------------------------------------- screenshot

    private fun screenshotTool() = McpToolSpec(
        name = "linux_gui_screenshot",
        description = "Capture the Xvfb :1 framebuffer as a downscaled PNG " +
            "(max 800px wide). Returns an image block, or a clean diagnostic " +
            "when the desktop is not running.",
        schema = toolSchema(
            buildJsonObject {
                put("max_width", buildJsonObject {
                    put("type", "integer")
                    put("description", "Resize cap in pixels (default 800, max 1280).")
                })
            },
        ),
    ) { args ->
        val engine = engineProvider()
            ?: return@McpToolSpec ToolOutcome.Text(
                text = "Sandbox engine is not bootstrapped yet — run setup first.",
                isError = true,
            )
        val maxWidth = (
            (args?.get("max_width") as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toIntOrNull()
            ?: 800
        ).coerceIn(64, 1280)

        val check = runner.sh(
            engine,
            "test -S /tmp/.X11-unix/X1 && echo XVFB_UP || echo XVFB_DOWN",
            CHECK_TIMEOUT_MS,
        )
        if (!check.succeeded || "XVFB_UP" !in check.output) {
            return@McpToolSpec ToolOutcome.Text(
                text = "Xvfb :1 is not running (no /tmp/.X11-unix/X1) — " +
                    "the desktop stage has not started or the supervisor stopped it.",
                isError = true,
            )
        }

        // M4.5: scrot replaces ImageMagick's `import` (apt bloat hotfix);
        // DesktopCapture shares the exact path with the Live Preview pane.
        val png = withContext(Dispatchers.IO) {
            DesktopCapture.capturePng(paths, engine, maxWidth)
        } ?: return@McpToolSpec ToolOutcome.Text(
            text = "screenshot failed (Xvfb down, capture error, or readback failed)",
            isError = true,
        )
        val base64 = java.util.Base64.getEncoder().encodeToString(png)
        ToolOutcome.Multi(
            parts = listOf(
                ToolOutcome.Text("screenshot ${maxWidth}px cap, ${png.size} bytes"),
                ToolOutcome.Image(base64),
            ),
        )
    }

    private fun inputTool() = McpToolSpec(
        name = "linux_gui_input",
        description = "Drive the Xvfb :1 desktop with xdotool: click, " +
            "rightclick, dblclick, move, drag, type and key combos " +
            "(e.g. 'ctrl+c'). Coordinates are pixels on the 1280x720 screen.",
        schema = toolSchema(
            buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put(
                        "enum",
                        kotlinx.serialization.json.JsonArray(
                            listOf("click", "rightclick", "dblclick", "move", "drag", "type", "key")
                                .map { kotlinx.serialization.json.JsonPrimitive(it) },
                        ),
                    )
                })
                put("x", buildJsonObject { put("type", "integer") })
                put("y", buildJsonObject { put("type", "integer") })
                put("to_x", buildJsonObject { put("type", "integer") })
                put("to_y", buildJsonObject { put("type", "integer") })
                put("text", buildJsonObject { put("type", "string") })
                put("keys", buildJsonObject {
                    put("type", "string")
                    put("description", "xdotool key combo, e.g. 'ctrl+shift+t'.")
                })
                put("return_screenshot", buildJsonObject {
                    put("type", "boolean")
                    put("default", false)
                    put(
                        "description",
                        "When true, also capture and return the Xvfb frame " +
                            "after the input (image block alongside the ok text).",
                    )
                })
            },
            required = listOf("action"),
        ),
    ) { args ->
        val engine = engineProvider()
            ?: return@McpToolSpec ToolOutcome.Text(
                text = "Sandbox engine is not bootstrapped yet — run setup first.",
                isError = true,
            )
        val steps = try {
            GuiInput.steps(args ?: throw IllegalArgumentException("missing arguments"))
        } catch (error: IllegalArgumentException) {
            return@McpToolSpec ToolOutcome.Text(text = error.message ?: "invalid input", isError = true)
        }

        val display = mapOf("DISPLAY" to ":1")
        val outputs = mutableListOf<String>()
        for (step in steps) {
            val result = runner.run(engine, step, INPUT_TIMEOUT_MS, extraEnv = display)
            if (!result.succeeded) {
                return@McpToolSpec ToolOutcome.Text(
                    text = "xdotool failed (${step.joinToString(" ")}): " +
                        result.output.take(300),
                    isError = true,
                )
            }
            outputs += result.output
        }
        // P2: broadcast the tap coordinates for the preview's animated
        // AI tap indicator (click-family actions only).
        val action = (args?.get("action") as? kotlinx.serialization.json.JsonPrimitive)?.content
        if (TapBus.tapAction(action)) {
            val tx = (args?.get("x") as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.toIntOrNull()
            val ty = (args?.get("y") as? kotlinx.serialization.json.JsonPrimitive)
                ?.contentOrNull?.toIntOrNull()
            if (tx != null && ty != null) TapBus.broadcast(tx, ty, "linux_gui_input")
        }
        val ok = ToolOutcome.Text("ok: " + steps.joinToString(" + ") { it.drop(1).joinToString(" ") })
        val wantShot = (args?.get("return_screenshot") as? kotlinx.serialization.json.JsonPrimitive)
            ?.contentOrNull?.toBoolean() == true
        if (!wantShot) return@McpToolSpec ok
        val png = DesktopCapture.capturePng(paths, engine, 1280)
            ?: return@McpToolSpec ToolOutcome.Text(
                text = "ok (screenshot unavailable — Xvfb down?)",
                isError = false,
            )
        ToolOutcome.Multi(
            parts = listOf(
                ok,
                ToolOutcome.Image(java.util.Base64.getEncoder().encodeToString(png)),
            ),
        )
    }

    // ----------------------------------------------------------------- status

    private fun statusTool() = McpToolSpec(
        name = "sandbox_status",
        description = "Live sandbox facts: active container engine, uptime, " +
            "disk usage, Xvfb state, and counts of discovered skills and " +
            "configured MCP servers (OpenCode + Claude).",
        schema = toolSchema(buildJsonObject {}),
    ) { _ ->
        val engine = engineProvider()
        val measurements = if (engine == null) {
            emptyMap()
        } else {
            runCatching {
                val out = runner.sh(engine, STATUS_SCRIPT, CHECK_TIMEOUT_MS).output
                parseMeasurements(out)
            }.getOrDefault(emptyMap())
        }
        val base = SandboxStatusReport.render(
            engine = engine?.let { if (it == EngineChoice.SHROOT) "Shroot" else "PRoot" },
            uptimeSeconds = measurements["uptime"]?.toDoubleOrNull(),
            disk = measurements["disk"],
            xvfb = desktopAlive() || measurements["xvfb"] == "yes",
            skillCount = measurements["skills"]?.toIntOrNull(),
            mcpOpenCodeCount = measurements["mcp_opencode"]?.toIntOrNull(),
            mcpClaudeCount = measurements["mcp_claude"]?.toIntOrNull(),
        )
        val running = runningApks()
        val report = if (running.isEmpty()) {
            base
        } else {
            base + "\nrunning sandboxed APKs: " + running.joinToString(", ")
        }
        ToolOutcome.Text(report)
    }

    companion object {
        private const val CHECK_TIMEOUT_MS = 5_000L
        private const val CAPTURE_TIMEOUT_MS = 30_000L
        private const val INPUT_TIMEOUT_MS = 10_000L
        private const val PATH_RESOLVE_TIMEOUT_MS = 5_000L

        /** One-shot `key=value` inventory of the live container. */
        internal val STATUS_SCRIPT = """
            printf 'uptime='; cut -d' ' -f1 /proc/uptime 2>/dev/null || echo unknown
            printf 'disk='; df -P / 2>/dev/null | awk 'NR==2{print $3"/"$2" ("$5")"}' || echo unknown
            printf 'xvfb='; test -S /tmp/.X11-unix/X1 && echo yes || echo no
            printf 'skills='; ls -1 /root/.agents/skills 2>/dev/null | wc -l
            printf 'mcp_opencode='; jq '(((.mcp//{})|del(.servers)) + (.mcp.servers//{}))|length' "${'$'}HOME/.config/opencode/opencode.json" 2>/dev/null || echo 0
            printf 'mcp_claude='; jq '(.mcpServers//{})|length' "${'$'}HOME/.claude/.mcp.json" 2>/dev/null || echo 0
        """.trimIndent()

        internal fun parseMeasurements(output: String): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            for (line in output.lineSequence()) {
                val idx = line.indexOf('=')
                if (idx <= 0) continue
                map[line.substring(0, idx)] = line.substring(idx + 1).trim()
            }
            return map
        }
    }
}

/**
 * xdotool step builder — pure, argv-only (no shell), so a hostile `text`
 * or `keys` value can never escape the argument list. Drag executes as
 * mousedown → mousemove → mouseup across [steps].
 */
object GuiInput {

    private val KEY_COMBO = Regex("^[A-Za-z0-9_+-]+(\\+[A-Za-z0-9_+-]+)*$")

    fun steps(args: kotlinx.serialization.json.JsonObject): List<List<String>> {
        val action = args.string("action")
            ?: throw IllegalArgumentException("missing required 'action'")
        val x = args.int("x")
        val y = args.int("y")
        fun needXY(): Pair<Int, Int> {
            val vx = x ?: throw IllegalArgumentException("'$action' requires 'x'")
            val vy = y ?: throw IllegalArgumentException("'$action' requires 'y'")
            return vx to vy
        }
        return when (action) {
            "move" -> {
                val (vx, vy) = needXY()
                listOf(listOf("xdotool", "mousemove", "$vx", "$vy"))
            }
            "click", "rightclick", "dblclick" -> {
                val (vx, vy) = needXY()
                val button = when (action) {
                    "rightclick" -> "3"
                    else -> "1"
                }
                val base = listOf("xdotool", "mousemove", "$vx", "$vy")
                when (action) {
                    "dblclick" -> listOf(
                        base,
                        listOf("xdotool", "click", "--repeat", "2", "--delay", "120", button),
                    )
                    else -> listOf(base + listOf("click", button))
                }
            }
            "drag" -> {
                val (vx, vy) = needXY()
                val tx = args.int("to_x") ?: throw IllegalArgumentException("'drag' requires 'to_x'")
                val ty = args.int("to_y") ?: throw IllegalArgumentException("'drag' requires 'to_y'")
                listOf(
                    listOf("xdotool", "mousemove", "$vx", "$vy"),
                    listOf("xdotool", "mousedown", "1"),
                    listOf("xdotool", "mousemove", "$tx", "$ty"),
                    listOf("xdotool", "mouseup", "1"),
                )
            }
            "type" -> {
                val text = args.string("text")
                    ?: throw IllegalArgumentException("'type' requires 'text'")
                if (text.isEmpty()) throw IllegalArgumentException("'text' must not be empty")
                if (text.length > 4_096) throw IllegalArgumentException("'text' too long (max 4096)")
                listOf(listOf("xdotool", "type", "--clearmodifiers", "--delay", "25", text))
            }
            "key" -> {
                val keys = args.string("keys")
                    ?: throw IllegalArgumentException("'key' requires 'keys'")
                if (!KEY_COMBO.matches(keys)) {
                    throw IllegalArgumentException(
                        "'keys' must be an xdotool combo like 'ctrl+c' (got '$keys')",
                    )
                }
                listOf(listOf("xdotool", "key", "--clearmodifiers", keys))
            }
            else -> throw IllegalArgumentException(
                "unknown action '$action' (click|rightclick|dblclick|move|drag|type|key)",
            )
        }
    }

    private fun kotlinx.serialization.json.JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)
            ?.let { if (it.isString) it.content else null }

    private fun kotlinx.serialization.json.JsonObject.int(key: String): Int? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
}

/** Pure status renderer — unit-tested without a container. */
object SandboxStatusReport {
    fun render(
        engine: String?,
        uptimeSeconds: Double?,
        disk: String?,
        xvfb: Boolean,
        skillCount: Int?,
        mcpOpenCodeCount: Int?,
        mcpClaudeCount: Int?,
    ): String = buildJsonObject {
        put("engine", engine ?: "not bootstrapped")
        put("uptime_seconds", uptimeSeconds)
        put("disk_used_total", disk)
        put("xvfb_running", xvfb)
        put("skills_discovered", skillCount)
        put("mcp_servers_opencode", mcpOpenCodeCount)
        put("mcp_servers_claude", mcpClaudeCount)
    }.toString()
}
