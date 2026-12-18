package dev.nazatric.kubedroid.agent.mcp

import dev.nazatric.kubedroid.core.agent.ProjectWorkspace
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Read-only project tools exposed by the built-in embedded MCP server. */
object McpWorkspaceTools {
    fun create(filesDirectory: File): McpProtocolHandler {
        val workspace = ProjectWorkspace(filesDirectory)
        val tools = listOf(
            McpTool("projects.list", "List workspace projects", objectSchema()),
            McpTool("projects.files", "List files in a project", objectSchema("project")),
            McpTool("projects.read", "Read a project text file", objectSchema("project", "path")),
        )
        return McpProtocolHandler(tools, McpToolInvoker { name, args ->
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
                    buildJsonObject {
                        put("path", path)
                        put("text", workspace.read(project, path))
                    }
                }
                else -> error("Unknown tool")
            }
        })
    }

    private fun objectSchema(vararg required: String): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            if ("project" in required) put("project", buildJsonObject { put("type", "string"); put("description", "Project name") })
            if ("path" in required) put("path", buildJsonObject { put("type", "string"); put("description", "Project-relative file path") })
        })
        put("required", JsonArray(required.map { JsonPrimitive(it) }))
        put("additionalProperties", false)
    }

    private fun JsonObject.requiredString(key: String): String =
        this[key]?.let { (it as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }
            ?: throw IllegalArgumentException("Missing $key")
}
