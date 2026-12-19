package dev.nazatric.kubedroid.agent.mcp

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test

class McpProtocolTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun listsAndCallsRegisteredTools() = runBlocking {
        val handler = McpProtocolHandler(
            listOf(McpTool("echo", "Returns input")),
            McpToolInvoker { name, args ->
                assertEquals("echo", name)
                args["value"]!!
            },
        )
        val listing = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")).jsonObject
        assertEquals("echo", listing["result"]!!.jsonObject["tools"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        val called = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"echo","arguments":{"value":"ok"}}}""")).jsonObject
        assertEquals("ok", called["result"]!!.jsonObject["structuredContent"]!!.jsonPrimitive.content)
    }

    @Test fun rejectsUnknownToolsAndMatchesAnchoredGlobs() = runBlocking {
        val handler = McpProtocolHandler(emptyList(), McpToolInvoker { _, _ -> error("must not invoke") })
        val response = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"missing"}}""")).jsonObject
        assertTrue(response.containsKey("error"))
        assertTrue(McpToolFilter.matches("file.read", listOf("file.*")))
        assertTrue(McpToolFilter.matches("tool-7", listOf("tool-?")))
        assertTrue(!McpToolFilter.matches("x-file.read", listOf("file.*")))
    }

    @Test fun builtInWorkspaceToolsExposeProjectFilesReadOnly() = runBlocking {
        val root = temporaryFolder.newFolder("workspace")
        val project = dev.nazatric.kubedroid.core.agent.ProjectWorkspace(root).create("demo")
        java.io.File(project.directory, "hello.txt").writeText("hello")
        val handler = McpWorkspaceTools.create(root)
        val result = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"projects.read","arguments":{"project":"demo","path":"hello.txt"}}}""")).jsonObject
        assertEquals("hello", result["result"]!!.jsonObject["structuredContent"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun phoneToolsAreFilteredDynamicallyAndCallbacksRunOnlyWhenEnabled() = runBlocking {
        val root = temporaryFolder.newFolder("phone-tools")
        val enabled = mutableSetOf("phone.alert")
        val handler = McpWorkspaceTools.create(
            root,
            enabledTools = { enabled },
            phoneTools = McpPhoneToolCallbacks(
                alert = { kotlinx.serialization.json.JsonPrimitive("sent:$it") },
                deviceInfo = { kotlinx.serialization.json.JsonPrimitive("device") },
                clipboardRead = { kotlinx.serialization.json.JsonPrimitive("clipboard") },
                clipboardCopy = { kotlinx.serialization.json.JsonPrimitive("copied:$it") },
            ),
        )
        val list = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")).jsonObject
        assertEquals(listOf("phone.alert"), list["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content })
        val response = handler.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"phone.alert","arguments":{"message":"done"}}}""")
        assertEquals("sent:done", Json.parseToJsonElement(response).jsonObject["result"]!!.jsonObject["structuredContent"]!!.jsonPrimitive.content)
        enabled.clear()
        val hidden = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":3,"method":"tools/list"}""")).jsonObject
        assertTrue(hidden["result"]!!.jsonObject["tools"]!!.jsonArray.isEmpty())
    }

    @Test fun desktopToolsStayHiddenUntilEnabledAndValidateTheAppName() = runBlocking {
        val enabled = mutableSetOf<String>()
        val handler = McpWorkspaceTools.create(
            temporaryFolder.newFolder("desktop-tools"),
            enabledTools = { enabled },
            phoneTools = McpPhoneToolCallbacks(
                alert = { kotlinx.serialization.json.JsonPrimitive("sent") },
                deviceInfo = { kotlinx.serialization.json.JsonPrimitive("device") },
                clipboardRead = { kotlinx.serialization.json.JsonPrimitive("clipboard") },
                clipboardCopy = { kotlinx.serialization.json.JsonPrimitive("copied") },
                desktopStatus = { kotlinx.serialization.json.JsonPrimitive("running") },
                desktopOpenApp = { kotlinx.serialization.json.JsonPrimitive("opened:$it") },
                desktopStop = { kotlinx.serialization.json.JsonPrimitive("stopped") },
            ),
        )
        val hidden = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""")).jsonObject
        assertTrue(hidden["result"]!!.jsonObject["tools"]!!.jsonArray.isEmpty())
        enabled += "desktop.*"
        val visible = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")).jsonObject
        assertEquals(setOf("desktop.status", "desktop.open_app", "desktop.stop"), visible["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet())
        val opened = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"desktop.open_app","arguments":{"app":"browser"}}}""")).jsonObject
        assertEquals("opened:browser", opened["result"]!!.jsonObject["structuredContent"]!!.jsonPrimitive.content)
        val invalid = Json.parseToJsonElement(handler.handle("""{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"desktop.open_app","arguments":{"app":"; id"}}}""")).jsonObject
        assertTrue(invalid.containsKey("error"))
    }

    @Test fun configRoundTripsAndInvalidStorageIsSafe() {
        val configs = listOf(McpServerConfig("local", command = "/usr/bin/mcp", args = listOf("--stdio"), toolAllowList = listOf("read.*")))
        assertEquals(configs, McpServerConfigCodec.decode(McpServerConfigCodec.encode(configs)))
        assertTrue(McpServerConfigCodec.decode("not json").isEmpty())
    }
}
