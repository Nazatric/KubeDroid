package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.sandbox.McpEndpoint
import java.net.InetSocketAddress
import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-3: the launch crash `BindException: Address already in use`
 * (127.0.0.1:8787, DefaultDispatcher-worker-4). With a dummy listener
 * holding 8787 — exactly what a racing start or a fast stop/start
 * leaves behind — `KubedroidMcpHost.start()` must fall back to an
 * OS-assigned loopback port, publish that ACTUAL port, never throw, and
 * stay idempotent on a second call.
 */
class KubedroidMcpHostBindTest {

    @After
    fun tearDown() {
        KubedroidMcpHost.stop()
    }

    @Test
    fun `start falls back to an open loopback port when 8787 is taken`() {
        val dummy = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("127.0.0.1", McpEndpoint.PORT))
        }
        try {
            val first = KubedroidMcpHost.start(ToolRegistry())
            assertTrue(
                "start must succeed without throwing BindException: " +
                    first.exceptionOrNull()?.let { it.toString() },
                first.isSuccess,
            )
            val url = McpEndpoint.url ?: error("McpEndpoint was not published")
            assertTrue(
                "published URL must carry the ACTUAL bound port, not 8787: $url",
                !url.contains(":${McpEndpoint.PORT}/"),
            )
            assertTrue("URL must stay loopback: $url", url.startsWith("http://127.0.0.1:"))
            assertTrue("URL must end with the MCP path: $url", url.endsWith(McpEndpoint.PATH))
            assertTrue("host must report running", KubedroidMcpHost.isRunning())

            // Idempotent: a second start keeps the SAME live endpoint.
            val second = KubedroidMcpHost.start(ToolRegistry())
            assertTrue(second.isSuccess)
            assertEquals(url, McpEndpoint.url)
        } finally {
            dummy.close()
        }
    }

    @Test
    fun `pickPort prefers 8787 when it is free`() {
        KubedroidMcpHost.stop()
        assertEquals(McpEndpoint.PORT, KubedroidMcpHost.pickPort())
    }

    @Test
    fun `pickPort falls back while 8787 is held`() {
        val dummy = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("127.0.0.1", McpEndpoint.PORT))
        }
        try {
            val port = KubedroidMcpHost.pickPort()
            assertNotEquals(McpEndpoint.PORT, port)
            assertTrue("fallback port must be a real ephemeral port: $port", port in 1..65535)
        } finally {
            dummy.close()
        }
    }
}
