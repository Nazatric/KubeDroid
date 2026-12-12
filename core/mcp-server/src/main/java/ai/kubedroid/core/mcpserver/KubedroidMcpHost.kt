package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.sandbox.McpEndpoint
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.cio.CIO
import io.ktor.server.request.path
import io.ktor.server.response.respondText
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ContentBlock
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import java.security.SecureRandom
import java.util.Base64

/**
 * Embedded host MCP server (M4): loopback-only `127.0.0.1:8787/mcp`,
 * per-boot Bearer token, real tool handlers from a [ToolRegistry].
 *
 * Lifecycle: [start] when [ai.kubedroid.core.sandbox.SandboxRuntime]
 * reports the foreground service attached, [stop] when it detaches —
 * wired from the app module so `:core:sandbox` never depends on the SDK.
 */
object KubedroidMcpHost {

    private const val SERVER_NAME = "kubedroid-host"
    private const val SERVER_VERSION = "1.0.0"
    private const val TOKEN_BYTES = 32

    private val random = SecureRandom()

    /**
     * P0-3: start/stop are serialized — the eager start in
     * `KubeDroidApp.onCreate` and the service-attached watcher used to
     * race a check-then-act on [embedded], double-binding 8787.
     */
    private val startLock = Any()

    @Volatile
    private var embedded: EmbeddedServer<*, *>? = null

    @Volatile
    var lastError: String? = null
        private set

    fun isRunning(): Boolean = embedded != null

    /**
     * Idempotent, thread-safe start: publishes [McpEndpoint] (with the
     * ACTUAL bound port) then binds the loopback server. When 8787 is
     * already taken — a racing start, a lingering socket after a fast
     * stop/start, or any other listener — the host falls back to an
     * OS-assigned loopback port instead of throwing `BindException`
     * (P0-3: that exception escaped on a Default dispatcher and killed
     * the process at launch).
     */
    fun start(registry: ToolRegistry): Result<Unit> {
        synchronized(startLock) {
            if (embedded == null) {
                return try {
                    val token = newToken()
                    val server = buildServer(registry)
                    val port = pickPort()
                    val engine = embeddedServer(CIO, host = "127.0.0.1", port = port) {
                        bearerGate(token)
                        mcpStreamableHttp(path = McpEndpoint.PATH) { server }
                    }
                    engine.start(wait = false)
                    embedded = engine
                    McpEndpoint.publish(token, port)
                    lastError = null
                    Result.success(Unit)
                } catch (error: Exception) {
                    lastError = error.message ?: error::class.java.simpleName
                    Result.failure(error)
                }
            }
        }
        // Already running (or just started above): idempotent.
        return Result.success(Unit)
    }

    /**
     * P0-3 probe: [McpEndpoint.PORT] when it can be bound right now,
     * otherwise an OS-assigned loopback port (port 0) — the caller binds
     * that port immediately under [startLock].
     */
    internal fun pickPort(): Int {
        try {
            java.net.ServerSocket().use { probe ->
                probe.reuseAddress = true
                probe.bind(java.net.InetSocketAddress("127.0.0.1", McpEndpoint.PORT))
                return McpEndpoint.PORT
            }
        } catch (_: java.net.BindException) {
            // Occupied — fall through to an OS-assigned port.
        }
        // NOTE: `ServerSocket(0)` would bind in the CONSTRUCTOR, making
        // the follow-up bind() throw "Already bound" — start with an
        // UNBOUND socket (no-arg ctor) and bind port 0 once.
        return java.net.ServerSocket().use { probe ->
            probe.reuseAddress = true
            probe.bind(java.net.InetSocketAddress("127.0.0.1", 0))
            probe.localPort
        }
    }

    fun stop() {
        synchronized(startLock) {
            val engine = embedded ?: return
            embedded = null
            McpEndpoint.clear()
            runCatching { engine.stop(gracePeriodMillis = 500, timeoutMillis = 2_000) }
                .onFailure { lastError = it.message }
        }
    }

    /** Exposed for tests: fresh 256-bit base64url token. */
    fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun buildServer(registry: ToolRegistry): Server {
        val server = Server(
            serverInfo = Implementation(name = SERVER_NAME, version = SERVER_VERSION),
            options = ServerOptions(
                capabilities = ServerCapabilities(
                    tools = ServerCapabilities.Tools(listChanged = true),
                ),
            ),
        )
        for (spec in registry.snapshot()) {
            server.addTool(
                name = spec.name,
                description = spec.description,
                inputSchema = ToolSchema(properties = spec.schema),
            ) { request ->
                val outcome = try {
                    spec.handler(request.params.arguments)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    ToolOutcome.Text(
                        text = "${spec.name} failed: ${error.message ?: error::class.java.simpleName}",
                        isError = true,
                    )
                }
                outcome.toCallToolResult()
        }
        }
        return server
    }

    /**
     * Bearer gate: every request under [McpEndpoint.PATH] must carry
     * `Authorization: Bearer <token>` or it is rejected with 401 before the
     * MCP routes run. Registered before [mcpStreamableHttp] so it wins the
     * Call phase ordering.
     */
    private fun Application.bearerGate(expected: String) {
        intercept(ApplicationCallPipeline.Call) {
            val path = context.request.path()
            if (path == McpEndpoint.PATH || path.startsWith("${McpEndpoint.PATH}/")) {
                val auth = context.request.headers[HttpHeaders.Authorization]
                if (auth != "Bearer $expected") {
                    context.respondText(
                        text = "unauthorized",
                        status = HttpStatusCode.Unauthorized,
                        contentType = ContentType.Text.Plain,
                    )
                    finish()
                }
            }
        }
    }

    private fun ToolOutcome.toCallToolResult(): CallToolResult =
        CallToolResult(content = toContentBlocks())

    private fun ToolOutcome.toContentBlocks(): List<ContentBlock> = when (this) {
        is ToolOutcome.Text -> listOf(TextContent(text))
        is ToolOutcome.Image -> listOf(ImageContent(data = base64Png, mimeType = "image/png"))
        is ToolOutcome.Multi -> parts.flatMap { it.toContentBlocks() }
    }
}
