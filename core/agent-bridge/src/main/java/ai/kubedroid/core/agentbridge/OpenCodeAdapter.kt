package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.SecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.sandbox.ContainerCommand
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxCommand
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.BufferedReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * `opencode serve` over HTTP + SSE (RESEARCH §5a, ARCHITECTURE §5).
 *
 * Boot spawns the server inside the Linux sandbox (never on the Android
 * host), probes the `/global/health` vs `/api/global/health` discrepancy
 * once, and caches the winning prefix. Every failure is a [Result] or an
 * [AgentEvent.Failed] with a technical code — nothing is swallowed.
 */
class OpenCodeAdapter(
    private val paths: SandboxPaths,
    private val engine: EngineChoice,
    private val vault: SecretVault,
    private val transport: HttpTransport = UrlHttpTransport(),
    private val port: Int = OpenCodeProtocol.DEFAULT_PORT,
    private val spawn: (ContainerCommand) -> Process = { it.processBuilder.start() },
) : AgentEngine {

    override val id: EngineId = EngineId.OPENCODE

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var serveProcess: Process? = null
    private var prefix: String? = null
    private var password: String = ""
    private var lastBootError: String? = null
    private val serveLog = StringBuilder()

    private val baseUrl: String get() = "http://127.0.0.1:$port${prefix ?: ""}"

    override suspend fun boot(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            password = vault.get(VaultKeys.OPENCODE_SERVER_PASSWORD)
                ?: error("opencode server password missing from vault")
            ensureServe()
            probePrefix()
            lastBootError = null
        }.onFailure { lastBootError = it.message ?: it::class.java.simpleName }
    }

    private fun ensureServe() {
        val existing = serveProcess
        if (existing != null && existing.isAlive) return
        val command = SandboxCommand.opencodeServe(
            paths = paths,
            engine = engine,
            port = port,
            username = OpenCodeProtocol.USERNAME,
            password = password,
        )
        val process = spawn(command)
        // Drain stderr on a daemon thread so health() can quote a real
        // reason when boot fails.
        Thread {
            try {
                process.errorStream.bufferedReader().use { reader: BufferedReader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        synchronized(serveLog) {
                            if (serveLog.length < 8_000) serveLog.appendLine(line)
                        }
                    }
                }
            } catch (_: Exception) {
                // Stream closed when the process dies — log already captured.
            }
        }.apply { isDaemon = true; name = "opencode-serve-log" }.start()
        serveProcess = process
    }

    private suspend fun probePrefix() {
        val headers = OpenCodeProtocol.authHeaders(password)
        var lastStatus = "no response"
        repeat(BOOT_RETRIES) { attempt ->
            val unprefixed = runCatching {
                transport.get("http://127.0.0.1:$port/global/health", headers)
            }.getOrNull()
            val prefixed = runCatching {
                transport.get("http://127.0.0.1:$port/api/global/health", headers)
            }.getOrNull()
            val picked = OpenCodeProtocol.pickPrefix(
                unprefixed?.status ?: 0,
                prefixed?.status ?: 0,
            )
            if (picked != null) {
                prefix = picked
                return
            }
            lastStatus = "health " +
                (unprefixed?.status ?: "err") + "/" + (prefixed?.status ?: "err")
            val alive = serveProcess?.isAlive == true
            if (!alive) {
                val log = synchronized(serveLog) { serveLog.toString().take(600) }
                error("opencode serve exited during boot ($lastStatus); stderr: $log")
            }
            Thread.sleep(BOOT_RETRY_DELAY_MS)
            if (attempt == BOOT_RETRIES - 1) {
                val log = synchronized(serveLog) { serveLog.toString().take(600) }
                error("opencode health probe failed after $BOOT_RETRIES tries " +
                    "($lastStatus); stderr: $log")
            }
        }
    }

    override suspend fun listModels(): List<ModelRef> = withContext(Dispatchers.IO) {
        requirePrefix()
        val headers = OpenCodeProtocol.authHeaders(password)
        val merged = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        for (path in listOf("/provider", "/config/providers", "/model")) {
            val result = runCatching { transport.get(baseUrl + path, headers) }.getOrNull()
                ?: continue
            if (result.status !in 200..299) continue
            val element = runCatching { json.parseToJsonElement(result.body) }.getOrNull()
                ?: continue
            if (element is JsonObject) {
                for ((key, value) in element) merged.putIfAbsent(key, value)
            }
        }
        if (merged.isEmpty()) error("opencode model endpoints returned no data")
        OpenCodeProtocol.parseModels(JsonObject(merged))
    }

    override suspend fun newSession(projectDir: String): String = withContext(Dispatchers.IO) {
        requirePrefix()
        val headers = OpenCodeProtocol.authHeaders(password)
        val body = json.encodeToString(
            JsonObject.serializer(),
            JsonObject(mapOf("directory" to json.parseToJsonElement(OpenCodeProtocol.jsonString(projectDir)))),
        )
        val result = transport.post(baseUrl + "/session", headers, body)
        if (result.status !in 200..299) {
            error("POST /session HTTP ${result.status}: ${result.body.take(300)}")
        }
        val parsed = runCatching { json.parseToJsonElement(result.body).jsonObject }.getOrNull()
        val sessionId = parsed?.string("id") ?: parsed?.string("sessionID")
            ?: error("POST /session response has no id: ${result.body.take(300)}")
        sessionId
    }

    override fun send(
        sessionId: String,
        text: String,
        model: ModelRef?,
        effort: ReasoningEffort?,
        mode: AgentMode,
    ): Flow<AgentEvent> = flow {
        if (prefix == null) {
            emit(
                AgentEvent.Failed(
                    code = "opencode_not_booted",
                    detail = "server handshake has not succeeded — call boot() first",
                    retryable = true,
                ),
            )
            return@flow
        }
        val headers = OpenCodeProtocol.authHeaders(password)
        val body = OpenCodeProtocol.promptBody(text, model, effort, mode)
        val post = runCatching {
            transport.post("$baseUrl/session/$sessionId/prompt_async", headers, body)
        }.getOrElse { error ->
            emit(
                AgentEvent.Failed(
                    code = "prompt_post",
                    detail = error.message ?: error::class.java.simpleName,
                    retryable = true,
                ),
            )
            return@flow
        }
        if (post.status !in 200..299) {
            emit(
                AgentEvent.Failed(
                    code = "prompt_http_${post.status}",
                    detail = post.body.take(500),
                    retryable = post.status >= 500,
                ),
            )
            return@flow
        }
        emit(AgentEvent.Started(sessionId))
        val mapper = OpenCodeEventMapper(json)
        val sseParser = SseParser()
        var completed = false
        try {
            transport.sseLines("$baseUrl/event", headers).collect { line ->
                val parser = sseParser
                val frame = parser.feed(line) ?: return@collect
                for (event in mapper.map(frame, sessionId)) {
                    if (event is AgentEvent.Completed) completed = true
                    emit(event)
                }
            }
            val tail = sseParser.end()
            if (tail != null) {
                for (event in mapper.map(tail, sessionId)) {
                    if (event is AgentEvent.Completed) completed = true
                    emit(event)
                }
            }
            if (!completed) {
                emit(
                    AgentEvent.Failed(
                        code = "sse_closed",
                        detail = "event stream closed before session.idle",
                        retryable = true,
                    ),
                )
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            emit(
                AgentEvent.Failed(
                    code = "sse",
                    detail = error.message ?: error::class.java.simpleName,
                    retryable = true,
                ),
            )
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun abort(sessionId: String) = withContext(Dispatchers.IO) {
        requirePrefixOrNull() ?: return@withContext
        val headers = OpenCodeProtocol.authHeaders(password)
        runCatching {
            val result = transport.post("$baseUrl/session/$sessionId/abort", headers, "{}")
            if (result.status !in 200..299) {
                error("abort HTTP ${result.status}: ${result.body.take(200)}")
            }
        }.onFailure {
            // Surface, never swallow: the caller's flow is being cancelled anyway,
            // but health() must reflect a failed abort.
            lastBootError = "abort failed: ${it.message}"
        }
    }

    override suspend fun compact(sessionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requirePrefix()
            val headers = OpenCodeProtocol.authHeaders(password)
            val result = transport.post("$baseUrl/session/$sessionId/compact", headers, "{}")
            if (result.status !in 200..299) {
                error("compact HTTP ${result.status}: ${result.body.take(300)}")
            }
        }
    }

    override suspend fun resume(sessionId: String): String = sessionId

    override suspend fun health(): Health = withContext(Dispatchers.IO) {
        val alive = serveProcess?.isAlive == true
        val p = prefix
        if (!alive) {
            val log = synchronized(serveLog) { serveLog.toString().take(400) }
            return@withContext Health.Down(
                (lastBootError ?: "serve process not running") +
                    (if (log.isNotEmpty()) " | stderr: $log" else ""),
            )
        }
        if (p == null) return@withContext Health.Down(lastBootError ?: "handshake incomplete")
        val headers = OpenCodeProtocol.authHeaders(password)
        val result = runCatching {
            transport.get("http://127.0.0.1:$port$p/global/health", headers)
        }.getOrNull() ?: return@withContext Health.Down("health endpoint unreachable")
        if (result.status !in 200..299) {
            return@withContext Health.Down("health HTTP ${result.status}")
        }
        val version = runCatching {
            json.parseToJsonElement(result.body).jsonObject.string("version")
        }.getOrNull() ?: "unknown"
        Health.Up(version)
    }

    override suspend fun shutdown() = withContext(Dispatchers.IO) {
        serveProcess?.let { process ->
            process.destroy()
            if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        serveProcess = null
        prefix = null
    }

    private fun requirePrefix() {
        if (prefix == null) error("opencode adapter not booted (no cached path prefix)")
    }

    private fun requirePrefixOrNull(): String? = prefix

    private fun JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.let {
            if (it.isString) it.content else null
        }

    private companion object {
        const val BOOT_RETRIES = 20
        const val BOOT_RETRY_DELAY_MS = 500L
    }
}
