package dev.nazatric.kubedroid.core.runtime

import dev.nazatric.kubedroid.agent.acp.AcpClientReply
import dev.nazatric.kubedroid.agent.acp.AcpInboundFrame
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AcpWorkspaceFsHandlerTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val json = Json

    @Test fun readsAndWritesFilesInsideWorkspace() = runBlocking {
        val workspace = temporaryFolder.newFolder("workspace")
        val handler = AcpWorkspaceFsHandler(workspace)
        val write = request("fs/write_text_file", """{"path":"/workspace/note.txt","content":"hello"}""")
        assertTrue(handler.handle(write) is AcpClientReply.Success)
        assertEquals("hello", java.io.File(workspace, "note.txt").readText())
        val read = request("fs/read_text_file", """{"path":"/workspace/note.txt"}""")
        val reply = handler.handle(read) as AcpClientReply.Success
        assertEquals("hello", reply.result.jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test fun blocksTraversalAndAbsolutePathsOutsideWorkspace() = runBlocking {
        val workspace = temporaryFolder.newFolder("workspace-with-link")
        val outside = temporaryFolder.newFolder("outside")
        java.nio.file.Files.createSymbolicLink(java.io.File(workspace, "link").toPath(), outside.toPath())
        val handlerWithLink = AcpWorkspaceFsHandler(workspace)
        listOf("/workspace/../etc/passwd", "/root/.ssh/id_rsa", "/workspace/link/secret").forEach { path ->
            val reply = handlerWithLink.handle(request("fs/read_text_file", """{"path":"$path"}"""))
            assertTrue(reply is AcpClientReply.Failure)
            assertEquals(-32602, (reply as AcpClientReply.Failure).code)
        }
    }

    private fun request(method: String, params: String) = AcpInboundFrame.Request(
        id = json.parseToJsonElement("1"),
        method = method,
        params = json.parseToJsonElement(params).jsonObject,
    )
}
