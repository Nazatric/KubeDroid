package dev.nazatric.kubedroid.agent.mcp

import dev.nazatric.kubedroid.core.agent.ProjectWorkspace
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** App-provided Android actions exposed only when the matching Phone Tool is enabled. */
data class McpPhoneToolCallbacks(
    val alert: suspend (String) -> JsonElement,
    val deviceInfo: () -> JsonElement,
    val clipboardRead: () -> JsonElement,
    val clipboardCopy: (String) -> JsonElement,
    val desktopStatus: suspend () -> JsonElement = { JsonPrimitive("Desktop status is unavailable") },
    val desktopOpenApp: suspend (String) -> JsonElement = { throw IllegalStateException("Desktop control is unavailable") },
    val desktopStop: suspend () -> JsonElement = { throw IllegalStateException("Desktop control is unavailable") },
)

/** Project and opt-in phone actions exposed by the embedded MCP endpoint. */
object McpWorkspaceTools {
    fun create(
        filesDirectory: File,
        enabledTools: () -> Set<String> = { DEFAULT_WORKSPACE_TOOLS },
        phoneTools: McpPhoneToolCallbacks? = null,
        diagnostic: (String, String) -> Unit = { _, _ -> },
    ): McpProtocolHandler {
        val workspace = ProjectWorkspace(filesDirectory)
        val tools = buildList {
            add(McpTool("projects.list", "List workspace projects", objectSchema()))
            add(McpTool("projects.files", "List files in a project", objectSchema("project")))
            add(McpTool("projects.read", "Read a project text file", objectSchema("project", "path")))
            if (phoneTools != null) {
                add(McpTool("phone.alert", "Show a phone alert", objectSchema("message")))
                add(McpTool("phone.device_info", "Read Android version and battery", objectSchema()))
                add(McpTool("phone.clipboard_read", "Read clipboard text", objectSchema()))
                add(McpTool("phone.clipboard_copy", "Copy text to clipboard", objectSchema("text")))
                add(McpTool("desktop.status", "Check Linux desktop status", objectSchema()))
                add(McpTool("desktop.open_app", "Open a supported Linux app", objectSchema("app")))
                add(McpTool("desktop.stop", "Stop the Linux desktop", objectSchema()))
            }
        }
        return McpProtocolHandler(
            tools = tools,
            invoker = McpToolInvoker { name, args ->
                when (name) {
                    "projects.list" -> buildJsonArray {
                        workspace.projects().forEach { project -> add(buildJsonObject {
                            put("name", project.name)
                            put("isGitRepository", project.isGitRepository)
                        }) }
                    }
                    "projects.files" -> {
                        val project = args.requiredString("project")
                        buildJsonArray {
                            workspace.files(project).forEach { file -> add(buildJsonObject {
                                put("path", file.path)
                                put("sizeBytes", file.sizeBytes)
                            }) }
                        }
                    }
                    "projects.read" -> {
                        val project = args.requiredString("project")
                        val path = args.requiredString("path")
                        buildJsonObject { put("path", path); put("text", workspace.read(project, path)) }
                    }
                    "phone.alert" -> phoneTools?.alert(args.optionalString("message").ifBlank { "AI finished." }) ?: error("Phone tools are off")
                    "phone.device_info" -> phoneTools?.deviceInfo?.invoke() ?: error("Phone tools are off")
                    "phone.clipboard_read" -> phoneTools?.clipboardRead?.invoke() ?: error("Clipboard is off")
                    "phone.clipboard_copy" -> phoneTools?.clipboardCopy(args.requiredString("text")) ?: error("Clipboard is off")
                    "desktop.status" -> phoneTools?.desktopStatus?.invoke() ?: error("Desktop control is off")
                    "desktop.open_app" -> {
                        val app = args.requiredString("app")
                        require(app in SUPPORTED_DESKTOP_APPS) { "Choose terminal, browser, or files" }
                        phoneTools?.desktopOpenApp(app) ?: error("Desktop control is off")
                    }
                    "desktop.stop" -> phoneTools?.desktopStop?.invoke() ?: error("Desktop control is off")
                    else -> error("Unknown tool")
                }
            },
            toolAllowListProvider = { enabledTools().toList() },
            diagnostic = diagnostic,
        )
    }

    private fun objectSchema(vararg required: String): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            if ("project" in required) put("project", stringProperty("Project name"))
            if ("path" in required) put("path", stringProperty("Project-relative file path"))
            if ("message" in required) put("message", stringProperty("Alert message"))
            if ("text" in required) put("text", stringProperty("Text to copy"))
            if ("app" in required) put("app", stringProperty("Supported app: terminal, browser, or files"))
        })
        put("required", JsonArray(required.map { JsonPrimitive(it) }))
        put("additionalProperties", false)
    }

    private fun stringProperty(description: String) = buildJsonObject {
        put("type", "string"); put("description", description)
    }

    private fun JsonObject.requiredString(key: String): String =
        this[key]?.let { (it as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }
            ?: throw IllegalArgumentException("Missing $key")

    private fun JsonObject.optionalString(key: String): String =
        this[key]?.let { (it as? JsonPrimitive)?.content } ?: ""

    private val DEFAULT_WORKSPACE_TOOLS = setOf("projects.list", "projects.files", "projects.read")
    private val SUPPORTED_DESKTOP_APPS = setOf("terminal", "browser", "files")
}
