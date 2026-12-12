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
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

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
     * P1.5-b4: this lock is the ONE process-wide guard — four parallel
     * `start()` calls collapse into a single bind attempt plus
     * idempotent successes.
     */
    private val startLock = Any()

    @Volatile
    private var embedded: EmbeddedServer<*, *>? = null

    /** Scope carrying the engine's root job — cancelled in [stop]. */
    @Volatile
    private var hostScope: CoroutineScope? = null

    @Volatile
    var lastError: String? = null
        private set

    fun isRunning(): Boolean = embedded != null

    /**
     * Idempotent, thread-safe start (P1.5-b4).
     *
     * The old flow closed-then-rebound `pickPort()`, and — worse — the
     * CIO engine rethrows bind failures **asynchronously** inside its
     * startup coroutine (`startupJob.completeExceptionally` + `throw`),
     * whose scope derives from `GlobalScope` with NO
     * `CoroutineExceptionHandler`. That async rethrow is the
     * `java.net.BindException … DefaultDispatcher-worker-4` crash from
     * video_1.mp4 00:07: catching the synchronous `start()` exception
     * could NOT stop it.
     *
     * Fix, two layers:
     *  1. every engine is built via `scope.embeddedServer(...)` with a
     *     `SupervisorJob + CoroutineExceptionHandler`, so the SAME
     *     exception is recorded here instead of reaching the default
     *     uncaught handler;
     *  2. bind **8787 first with no probe** (zero TOCTOU window); if it
     *     is taken, stop that engine instance and bind `port = 0` —
     *     atomic OS assignment — then publish the real port from
     *     `resolvedConnectors()`.
     */
    fun start(registry: ToolRegistry): Result<Unit> {
        synchronized(startLock) {
            if (embedded != null) return Result.success(Unit)
            val engine = tryStart(registry, McpEndpoint.PORT)
                ?: tryStart(registry, 0)
                ?: return Result.failure(
                    IllegalStateException(
                        "mcp host could not bind a loopback port" +
                            (lastError?.let { ": $it" } ?: ""),
                    ),
                )
            embedded = engine
            lastError = null
            return Result.success(Unit)
        }
    }

    /**
     * One bind attempt on [port] (0 = OS-assigned). Returns null after
     * stopping the failed engine instance and recording [lastError] —
     * the caller falls through to the next attempt.
     */
    private fun tryStart(registry: ToolRegistry, port: Int): EmbeddedServer<*, *>? {
        val token = newToken()
        val server = buildServer(registry)
        // Swallowed async rethrows land here (diagnostics only — the
        // synchronous path below reports the real failure).
        val asyncErrors = ConcurrentLinkedQueue<Throwable>()
        val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default +
                CoroutineExceptionHandler { _, error -> asyncErrors.add(error) },
        )
        var started: EmbeddedServer<*, *>? = null
        return try {
            // `created` is a val — smart-cast-safe inside the lambdas
            // below (a captured var would not smart-cast).
            val created = scope.embeddedServer(CIO, host = "127.0.0.1", port = port) {
                bearerGate(token)
                mcpStreamableHttp(path = McpEndpoint.PATH) { server }
            }
            started = created
            // Non-suspend start → runBlockingBridge → startupJob.await():
            // a bind failure throws HERE, synchronously, where we catch it.
            created.start(wait = false)
            val boundPort = runBlocking {
                created.engine.resolvedConnectors()
            }.firstOrNull()?.port ?: 0
            if (boundPort <= 0) error("mcp host started but resolved no port")
            hostScope = scope
            McpEndpoint.publish(token, boundPort)
            created
        } catch (error: Throwable) {
            // Mandate: cleanly stop THIS engine instance before retrying.
            started?.let { failed ->
                runCatching { failed.stop(gracePeriodMillis = 100, timeoutMillis = 500) }
            }
            runCatching { scope.cancel() }
            val reported = asyncErrors.peek() ?: error
            lastError = reported.message ?: reported::class.java.simpleName
            null
        }
    }

    fun stop() {
        synchronized(startLock) {
            val engine = embedded ?: return
            val scope = hostScope
            embedded = null
            hostScope = null
            McpEndpoint.clear()
            runCatching { engine.stop(gracePeriodMillis = 500, timeoutMillis = 2_000) }
                .onFailure { lastError = it.message }
            scope?.cancel()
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
