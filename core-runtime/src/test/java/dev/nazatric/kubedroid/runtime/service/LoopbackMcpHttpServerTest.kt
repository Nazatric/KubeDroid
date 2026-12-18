package dev.nazatric.kubedroid.runtime.service

import dev.nazatric.kubedroid.agent.mcp.McpProtocolHandler
import dev.nazatric.kubedroid.agent.mcp.McpTool
import dev.nazatric.kubedroid.agent.mcp.McpToolInvoker
import java.net.Socket
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopbackMcpHttpServerTest {
    @Test fun requiresBearerTokenAndServesMcpRequestsOnlyOnLoopback() {
        val handler = McpProtocolHandler(listOf(McpTool("hello", "Test tool")), McpToolInvoker { _, _ -> kotlinx.serialization.json.JsonPrimitive("world") })
        LoopbackMcpHttpServer(handler).use { server ->
            val endpoint = server.start()
            assertTrue(endpoint.port > 0)
            assertTrue(endpoint.bearerToken.length >= 40)
            assertTrue(exchange(endpoint.port, null, """{"jsonrpc":"2.0","id":1,"method":"ping"}""").startsWith("HTTP/1.1 401"))
            val call = exchange(endpoint.port, endpoint.bearerToken, """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"hello","arguments":{}}}""")
            assertTrue(call.contains("HTTP/1.1 200"))
            assertTrue(call.contains("world"))
            assertTrue(exchange(endpoint.port, endpoint.bearerToken, "{}", "https://attacker.example").startsWith("HTTP/1.1 403"))
        }
    }

    private fun exchange(port: Int, token: String?, body: String, origin: String? = null): String {
        val bytes = body.toByteArray(Charsets.UTF_8)
        return Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3_000
            val headers = buildString {
                append("POST /mcp HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: ${bytes.size}\r\n")
                token?.let { append("Authorization: Bearer $it\r\n") }
                origin?.let { append("Origin: $it\r\n") }
                append("Connection: close\r\n\r\n")
            }
            socket.getOutputStream().apply { write(headers.toByteArray(Charsets.US_ASCII)); write(bytes); flush() }
            socket.getInputStream().bufferedReader().readText()
        }
    }
}
