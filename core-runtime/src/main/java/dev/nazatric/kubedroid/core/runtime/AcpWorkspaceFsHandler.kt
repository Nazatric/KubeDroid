package dev.nazatric.kubedroid.core.runtime

import dev.nazatric.kubedroid.agent.acp.AcpClientReply
import dev.nazatric.kubedroid.agent.acp.AcpClientRequestHandler
import dev.nazatric.kubedroid.agent.acp.AcpInboundFrame
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Workspace-only ACP file RPC. Canonical paths prevent traversal and symlink escapes. */
class AcpWorkspaceFsHandler(workspaceDirectory: File) : AcpClientRequestHandler {
    private val workspace = workspaceDirectory.canonicalFile.also { it.mkdirs() }

    override suspend fun handle(request: AcpInboundFrame.Request): AcpClientReply? {
        val params = request.params ?: return AcpClientReply.Failure(-32602, "Invalid params")
        val path = params["path"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
            ?: return AcpClientReply.Failure(-32602, "Invalid params")
        val target = resolve(path) ?: return AcpClientReply.Failure(-32602, "Invalid params")
        return when (request.method) {
            "fs/read_text_file" -> withContext(Dispatchers.IO) {
                runCatching {
                    require(target.isFile && target.length() <= MAX_FILE_BYTES) { "File not found or too large" }
                    AcpClientReply.Success(buildJsonObject { put("content", target.readText(Charsets.UTF_8)) })
                }.getOrElse { AcpClientReply.Failure(-32602, "Invalid file path") }
            }
            "fs/write_text_file" -> {
                val content = params["content"]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
                    ?: return AcpClientReply.Failure(-32602, "Invalid params")
                withContext(Dispatchers.IO) {
                    runCatching {
                        require(content.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) { "File is too large" }
                        val parent = target.parentFile ?: error("Parent folder is missing")
                        require(resolve(path) == target) { "Invalid file path" }
                        require(parent.isDirectory || parent.mkdirs()) { "Could not create parent folder" }
                        require(parent.canonicalFile.toPath().startsWith(workspace.toPath())) { "Invalid parent folder" }
                        require(resolve(path) == target) { "Invalid file path" }
                        target.writeText(content, Charsets.UTF_8)
                        AcpClientReply.Success(buildJsonObject { })
                    }.getOrElse { AcpClientReply.Failure(-32602, "Invalid file path") }
                }
            }
            else -> null
        }
    }

    private fun resolve(rawPath: String): File? {
        if (!rawPath.startsWith("/workspace/") || rawPath.contains('\\') || rawPath.any { it.code < 0x20 }) return null
        val relative = rawPath.removePrefix("/workspace/")
        if (relative.isBlank()) return null
        val normalized = File(workspace, relative).toPath().normalize().toFile()
        if (!normalized.toPath().startsWith(workspace.toPath())) return null
        val canonical = runCatching { normalized.canonicalFile }.getOrNull() ?: return null
        return canonical.takeIf { it.toPath().startsWith(workspace.toPath()) }
    }

    private companion object { const val MAX_FILE_BYTES = 2 * 1024 * 1024 }
}
