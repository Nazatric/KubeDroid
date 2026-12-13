package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.common.TapBus
import ai.kubedroid.core.apksandbox.AgentClient
import ai.kubedroid.core.apksandbox.AgentProtocol
import ai.kubedroid.core.apksandbox.ApkPackageManager
import ai.kubedroid.core.apksandbox.ApkSandbox
import ai.kubedroid.core.apksandbox.SandboxUiAgent
import ai.kubedroid.core.apksandbox.Snapshot
import ai.kubedroid.core.apksandbox.toDisplayString
import android.content.Context
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The twelve `apk_*` Milestone-5 tools. UI operations travel over the
 * agent local socket ([AgentClient]); package operations call the vendored
 * BlackBox engine directly ([ApkPackageManager]); `apk_logcat` reads the
 * host process log (`--pid=` filtered). Every failure is a clean
 * diagnostic, never a stack trace.
 */
class ApkTools(private val context: Context?) {

    fun registry(): ToolRegistry = ToolRegistry()
        .register(installTool())
        .register(uninstallTool())
        .register(listTool())
        .register(launchTool())
        .register(stopTool())
        .register(snapshotTool())
        .register(tapTool())
        .register(swipeTool())
        .register(typeTool())
        .register(keyTool())
        .register(screenshotTool())
        .register(logcatTool())

    // ----------------------------------------------------------- package ops

    private fun installTool() = McpToolSpec(
        name = "apk_install",
        description = "Install an APK into the zero-root sandbox from a path inside " +
            "the app data jail (e.g. sandbox/inbox/app.apk). Returns success and the " +
            "installed package name.",
        schema = toolSchema(
            buildJsonObject {
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "APK path — absolute under filesDir, or relative to it.")
                })
            },
            required = listOf("path"),
        ),
    ) { args ->
        val path = args.string("path")
            ?: return@McpToolSpec argError("apk_install", "path")
        val host = context
            ?: return@McpToolSpec ToolOutcome.Text("no application context", isError = true)
        val outcome = runCatching { ApkPackageManager.install(host, path) }
            .getOrElse { return@McpToolSpec error(it) }
        if (outcome.success) {
            ToolOutcome.Text("installed ${outcome.packageName}")
        } else {
            ToolOutcome.Text(
                text = "install failed for $path: ${outcome.message.ifBlank { "unknown error" }}",
                isError = true,
            )
        }
    }

    private fun uninstallTool() = McpToolSpec(
        name = "apk_uninstall",
        description = "Uninstall a sandboxed APK by package name.",
        schema = packageNameSchema(),
    ) { args ->
        val pkg = args.string("package") ?: return@McpToolSpec argError("apk_uninstall", "package")
        runCatching { ApkPackageManager.uninstall(pkg) }
            .getOrElse { return@McpToolSpec error(it) }
        ToolOutcome.Text("uninstalled $pkg")
    }

    private fun listTool() = McpToolSpec(
        name = "apk_list",
        description = "List APKs installed in the sandbox (package, version, label).",
        schema = toolSchema(buildJsonObject {}),
    ) {
        val host = context
            ?: return@McpToolSpec ToolOutcome.Text("no application context", isError = true)
        val apps = runCatching { ApkPackageManager.installed(host) }
            .getOrElse { return@McpToolSpec error(it) }
        if (apps.isEmpty()) {
            ToolOutcome.Text("no APKs installed in the sandbox yet")
        } else {
            ToolOutcome.Text(
                apps.joinToString("\n") { app ->
                    val version = app.versionName?.let { " $it" } ?: ""
                    "${app.packageName}$version — ${app.label}"
                },
            )
        }
    }

    private fun launchTool() = McpToolSpec(
        name = "apk_launch",
        description = "Launch a sandboxed APK's main activity (bring it to the foreground).",
        schema = packageNameSchema(),
    ) { args ->
        val pkg = args.string("package") ?: return@McpToolSpec argError("apk_launch", "package")
        val launched = runCatching { ApkPackageManager.launch(pkg) }
            .getOrElse { return@McpToolSpec error(it) }
        if (launched) {
            ToolOutcome.Text("launched $pkg")
        } else {
            ToolOutcome.Text(
                text = "no launchable activity for $pkg (is it installed?)",
                isError = true,
            )
        }
    }

    private fun stopTool() = McpToolSpec(
        name = "apk_stop",
        description = "Stop a sandboxed APK's processes and finish its activities.",
        schema = packageNameSchema(),
    ) { args ->
        val pkg = args.string("package") ?: return@McpToolSpec argError("apk_stop", "package")
        runCatching { ApkPackageManager.stop(pkg) }
            .getOrElse { return@McpToolSpec error(it) }
        ToolOutcome.Text("stopped $pkg")
    }

    // ------------------------------------------------------------- UI ops

    private fun snapshotTool() = McpToolSpec(
        name = "apk_snapshot",
        description = "Read the resumed sandboxed activity's view tree as a numbered " +
            "@eN accessibility list (ref, class, text, bounds, flags). In-memory, no " +
            "screenshot. Use the refs with apk_tap.",
        schema = toolSchema(buildJsonObject {}),
    ) {
        agentGuard() ?: run {
            val wire = AgentClient.payload(AgentProtocol.Request(newId(), "snapshot"))
            ToolOutcome.Text(Snapshot.fromWire(wire).toDisplayString())
        }
    }

    private fun tapTool() = McpToolSpec(
        name = "apk_tap",
        description = "Tap at window coordinates (from apk_snapshot bounds). Returns " +
            "the new Activity header and the +/~/- ref diff caused by the tap. " +
            "Set return_screenshot=true to also get the post-tap frame.",
        schema = toolSchema(
            buildJsonObject {
                put("x", buildJsonObject { put("type", "integer"); put("description", "Window X.") })
                put("y", buildJsonObject { put("type", "integer"); put("description", "Window Y.") })
                put("return_screenshot", buildJsonObject {
                    put("type", "boolean")
                    put("default", false)
                    put(
                        "description",
                        "When true, also capture and return the activity frame " +
                            "after the tap (image block alongside the diff text).",
                    )
                })
            },
            required = listOf("x", "y"),
        ),
    ) { args ->
        val x = args.int("x") ?: return@McpToolSpec argError("apk_tap", "x")
        val y = args.int("y") ?: return@McpToolSpec argError("apk_tap", "y")
        // P2: animated AI tap indicator in the Live preview.
        TapBus.broadcast(x, y, "apk_tap")
        val wantShot = (args?.get("return_screenshot") as? kotlinx.serialization.json.JsonPrimitive)
            ?.contentOrNull?.toBoolean() == true
        agentGuard() ?: run {
            val diff = diffRender(AgentClient.payload(AgentProtocol.Request(newId(), "tap", x = x, y = y)))
            if (!wantShot) return@McpToolSpec ToolOutcome.Text(diff)
            val base64 = runCatching {
                AgentClient.payload(AgentProtocol.Request(newId(), "screenshot", maxWidth = 1280))
            }.getOrNull()
            if (base64.isNullOrBlank()) return@McpToolSpec ToolOutcome.Text(diff)
            ToolOutcome.Multi(
                parts = listOf(ToolOutcome.Text(diff), ToolOutcome.Image(base64)),
            )
        }
    }

    private fun swipeTool() = McpToolSpec(
        name = "apk_swipe",
        description = "Swipe between two points in the resumed activity. Returns the " +
            "new Activity header and the ref diff caused by the swipe.",
        schema = toolSchema(
            buildJsonObject {
                put("x1", buildJsonObject { put("type", "integer"); put("description", "Start X.") })
                put("y1", buildJsonObject { put("type", "integer"); put("description", "Start Y.") })
                put("x2", buildJsonObject { put("type", "integer"); put("description", "End X.") })
                put("y2", buildJsonObject { put("type", "integer"); put("description", "End Y.") })
                put("duration_ms", buildJsonObject {
                    put("type", "integer")
                    put("description", "Swipe duration, default 300, max 5000.")
                })
            },
            required = listOf("x1", "y1", "x2", "y2"),
        ),
    ) { args ->
        val x1 = args.int("x1") ?: return@McpToolSpec argError("apk_swipe", "x1")
        val y1 = args.int("y1") ?: return@McpToolSpec argError("apk_swipe", "y1")
        val x2 = args.int("x2") ?: return@McpToolSpec argError("apk_swipe", "x2")
        val y2 = args.int("y2") ?: return@McpToolSpec argError("apk_swipe", "y2")
        val duration = (args.int("duration_ms") ?: 300).toLong().coerceIn(50, 5_000)
        agentGuard() ?: run {
            val payload = AgentClient.payload(
                AgentProtocol.Request(
                    newId(), "swipe",
                    x1 = x1, y1 = y1, x2 = x2, y2 = y2, durationMs = duration,
                ),
            )
            ToolOutcome.Text(diffRender(payload))
        }
    }

    private fun typeTool() = McpToolSpec(
        name = "apk_type",
        description = "Type text into the focused EditText of the resumed activity " +
            "(tap the field first with apk_tap). Returns the Activity header and ref diff.",
        schema = toolSchema(
            buildJsonObject {
                put("text", buildJsonObject {
                    put("type", "string")
                    put("description", "Text to insert at the cursor.")
                })
            },
            required = listOf("text"),
        ),
    ) { args ->
        val text = args.string("text") ?: return@McpToolSpec argError("apk_type", "text")
        agentGuard() ?: run {
            ToolOutcome.Text(diffRender(AgentClient.payload(AgentProtocol.Request(newId(), "type", text = text))))
        }
    }

    private fun keyTool() = McpToolSpec(
        name = "apk_key",
        description = "Send a key event (Android KeyEvent keycode, e.g. 66=ENTER, " +
            "111=ESCAPE, 4=BACK, 67=DEL) to the resumed activity. Returns the Activity " +
            "header and ref diff.",
        schema = toolSchema(
            buildJsonObject {
                put("keycode", buildJsonObject {
                    put("type", "integer")
                    put("description", "Android KeyEvent keycode.")
                })
                put("meta_state", buildJsonObject {
                    put("type", "integer")
                    put("description", "Android KeyEvent.META_* bitmask, default 0.")
                })
            },
            required = listOf("keycode"),
        ),
    ) { args ->
        val keycode = args.int("keycode") ?: return@McpToolSpec argError("apk_key", "keycode")
        val meta = args.int("meta_state") ?: 0
        agentGuard() ?: run {
            ToolOutcome.Text(diffRender(AgentClient.payload(AgentProtocol.Request(newId(), "key", keyCode = keycode, metaState = meta))))
        }
    }

    private fun screenshotTool() = McpToolSpec(
        name = "apk_screenshot",
        description = "PixelCopy screenshot of the resumed sandboxed activity as a " +
            "downscaled PNG (max 800px wide default). Returns an image block.",
        schema = toolSchema(
            buildJsonObject {
                put("max_width", buildJsonObject {
                    put("type", "integer")
                    put("description", "Resize cap in pixels (default 800, max 1280).")
                })
            },
        ),
    ) { args ->
        val maxWidth = (args.int("max_width") ?: 800).coerceIn(64, 1280)
        agentGuard() ?: run {
            val base64 = AgentClient.payload(AgentProtocol.Request(newId(), "screenshot", maxWidth = maxWidth))
            ToolOutcome.Multi(
                parts = listOf(
                    ToolOutcome.Text("captured sandboxed activity frame (max width $maxWidth px)"),
                    ToolOutcome.Image(base64Png = base64),
                ),
            )
        }
    }

    private fun logcatTool() = McpToolSpec(
        name = "apk_logcat",
        description = "Dump recent logcat lines for the host process (sandboxed APKs " +
            "run in-process), optionally filtered to one package name.",
        schema = toolSchema(
            buildJsonObject {
                put("lines", buildJsonObject {
                    put("type", "integer")
                    put("description", "Trailing lines to return (default 200, max 2000).")
                })
                put("package", buildJsonObject {
                    put("type", "string")
                    put("description", "Only lines containing this package name.")
                })
            },
        ),
    ) { args ->
        val lines = (args.int("lines") ?: 200).coerceIn(1, 2_000)
        val pkg = args.string("package")
        val output = runCatching { ApkPackageManager.logcat(lines, pkg) }
            .getOrElse { return@McpToolSpec error(it) }
        if (output.isBlank()) {
            ToolOutcome.Text("no logcat lines for pid ${ApkPackageManager.hostPid()}")
        } else {
            ToolOutcome.Text(output)
        }
    }

    // ------------------------------------------------------------- helpers

    /** Non-null when the agent is unusable — callers `?: run { … }` on it. */
    private fun agentGuard(): ToolOutcome.Text? = when {
        SandboxUiAgent.registered -> null
        ApkSandbox.initError != null -> ToolOutcome.Text(
            text = "sandbox engine degraded (${ApkSandbox.initError}) — UI tools unavailable",
            isError = true,
        )
        else -> ToolOutcome.Text(
            text = "sandbox agent is not registered (init did not run)",
            isError = true,
        )
    }

    private fun packageNameSchema() = toolSchema(
        buildJsonObject {
            put("package", buildJsonObject {
                put("type", "string")
                put("description", "Android package name.")
            })
        },
        required = listOf("package"),
    )

    private fun xySchema() = toolSchema(
        buildJsonObject {
            put("x", buildJsonObject { put("type", "integer"); put("description", "Window X.") })
            put("y", buildJsonObject { put("type", "integer"); put("description", "Window Y.") })
        },
        required = listOf("x", "y"),
    )

    private fun argError(tool: String, field: String) = ToolOutcome.Text(
        text = "$tool: missing required '$field'",
        isError = true,
    )

    private fun error(t: Throwable) = ToolOutcome.Text(
        text = t.message ?: t::class.java.simpleName,
        isError = true,
    )

    /** Renders the DiffPayload JSON (header + lines) as plain text. */
    private fun diffRender(payload: String): String = runCatching {
        val obj = AgentProtocol.json.parseToJsonElement(payload).jsonObject
        val header = obj["header"]?.jsonPrimitive?.content.orEmpty()
        val lines = obj["lines"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        (listOf(header) + lines).joinToString("\n")
    }.getOrDefault(payload)

    private fun newId(): String = UUID.randomUUID().toString()

    private fun JsonObject?.string(key: String): String? =
        (this?.get(key) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject?.int(key: String): Int? =
        (this?.get(key) as? JsonPrimitive)?.content?.toIntOrNull()
}
