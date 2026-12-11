package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.execCapture
import ai.kubedroid.core.sandbox.SandboxCommand
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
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
                    put("description", "Resize cap in pixels (default 800, max 1600).")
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
        ).coerceIn(64, 1600)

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
        // the downscale happens host-side in Kotlin below.
        val capture = runner.sh(
            engine,
            buildString {
                append("mkdir -p /root/.kubedroid && ")
                append("DISPLAY=:1 scrot -o /root/.kubedroid/shot.png && echo SHOT_OK || ")
                append("{ echo SHOT_FAIL; }")
            },
            CAPTURE_TIMEOUT_MS,
        )
        if (!capture.succeeded || "SHOT_OK" !in capture.output) {
            return@McpToolSpec ToolOutcome.Text(
                text = "screenshot failed: " + capture.diagnostics(),
                isError = true,
            )
        }

        val file = guestFile(engine, "root/.kubedroid/shot.png")
            ?: return@McpToolSpec ToolOutcome.Text(
                text = "could not resolve guest filesystem for image readback",
                isError = true,
            )
        val bytes = withContext(Dispatchers.IO) {
            runCatching { file.readBytes() }.getOrNull()
        } ?: return@McpToolSpec ToolOutcome.Text(
            text = "captured PNG missing at ${file.name} (readback failed)",
            isError = true,
        )
        val png = withContext(Dispatchers.Default) {
            downscalePng(bytes, maxWidth)
        } ?: return@McpToolSpec ToolOutcome.Text(
            text = "captured PNG could not be decoded (${bytes.size} bytes)",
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

    /**
     * Decodes the full-resolution capture and scales it down to
     * [maxWidth] pixels (never up), returning PNG bytes. Replaces the
     * in-container `convert -resize` step removed with ImageMagick.
     */
    private fun downscalePng(bytes: ByteArray, maxWidth: Int): ByteArray? {
        val decoded = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: return null
        val scale = (maxWidth.toFloat() / decoded.width).coerceAtMost(1f)
        val target = if (scale < 1f) {
            val scaled = android.graphics.Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
            if (scaled !== decoded) decoded.recycle()
            scaled
        } else {
            decoded
        }
        val output = java.io.ByteArrayOutputStream()
        target.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
        target.recycle()
        return output.toByteArray()
    }

    // ------------------------------------------------------------------ input

    private fun inputTool() = McpToolSpec(
        name = "linux_gui_input",
        description = "Drive the Xvfb :1 desktop with xdotool: click, " +
            "rightclick, dblclick, move, drag, type and key combos " +
            "(e.g. 'ctrl+c'). Coordinates are pixels on the 1600x2400 screen.",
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
        ToolOutcome.Text("ok: " + steps.joinToString(" + ") { it.drop(1).joinToString(" ") })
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
        val report = SandboxStatusReport.render(
            engine = engine?.let { if (it == EngineChoice.SHROOT) "Shroot" else "PRoot" },
            uptimeSeconds = measurements["uptime"]?.toDoubleOrNull(),
            disk = measurements["disk"],
            xvfb = desktopAlive() || measurements["xvfb"] == "yes",
            skillCount = measurements["skills"]?.toIntOrNull(),
            mcpOpenCodeCount = measurements["mcp_opencode"]?.toIntOrNull(),
            mcpClaudeCount = measurements["mcp_claude"]?.toIntOrNull(),
        )
        ToolOutcome.Text(report)
    }

    /** Host-visible path of a guest file (proot rootfs; shroot store via `path`). */
    private fun guestFile(engine: EngineChoice, relative: String): File? = when (engine) {
        EngineChoice.PROOT -> File(paths.rootfs, relative)
        EngineChoice.SHROOT -> {
            val result = runCatching {
                execCapture(shrootPathCommand(), PATH_RESOLVE_TIMEOUT_MS)
            }.getOrNull()
            val root = result?.output?.trim()?.takeIf { it.isNotEmpty() && result.exitCode == 0 }
            root?.let { File(it, relative) }
        }
    }

    private fun shrootPathCommand(): List<String> = listOf(
        paths.shrootCli.absolutePath,
        "--library", paths.shrootLibrary.absolutePath,
        "--runtime", paths.shrootRuntimeDir().absolutePath,
        "path", SandboxCommand.ENV_NAME,
    )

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
            printf 'mcp_opencode='; jq '(.mcp//{})|length' "${'$'}HOME/.config/opencode/opencode.json" 2>/dev/null || echo 0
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
