package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.SecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.sandbox.ContainerCommand
import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.McpEndpoint
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxCommand
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.BufferedReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.withLock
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
    /** Preferred loopback port (P1.1: probed at boot, never trusted blindly). */
    private val port: Int = OpenCodeProtocol.DEFAULT_PORT,
    private val spawn: (ContainerCommand) -> Process = { command ->
        // M6: children ride the single guest session when it is live —
        // never a second engine exec against the leased store.
        ai.kubedroid.core.sandbox.GuestSession.spawnFor(command)
            ?: command.processBuilder.start()
    },
    /**
     * P1.1: stops every stale KubeDroid `opencode serve` (guest-session
     * children outlive the app process and hold 4096 — the exact
     * `Is port 4096 in use?` device crash) BEFORE the port probe.
     * Injectable so unit tests never touch a real container.
     */
    private val killStaleServes: suspend () -> Unit = {
        ContainerRunner(paths).sh(
            engine = engine,
            // Bracketed pattern: the wrapper `sh -c` cmdline contains the
            // literal text and must never match itself.
            script = "pkill -f 'opencode[ ]serve' 2>/dev/null || true\nsleep 1",
            timeoutMs = 5_000,
        )
    },
) : AgentEngine {

    override val id: EngineId = EngineId.OPENCODE

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var serveProcess: Process? = null
    private var prefix: String? = null

    /**
     * P1.1: the port THIS adapter actually bound — chosen at boot by
     * [pickServePort] (4096 when free, else an OS-assigned loopback
     * port). Every request goes to `127.0.0.1:<activePort>` so a stale
     * server on another port can never be talked to.
     */
    @Volatile
    private var activePort: Int = port
    private var password: String = ""
    private var lastBootError: String? = null
    private var providerConfigNote: String? = null
    private var sharedBrainNote: String? = null
    private val serveLog = StringBuilder()

    /**
     * P0-4: every boot goes through this mutex — the Workspace start,
     * a model refresh and a prompt may all discover `prefix == null`
     * at once; two concurrent boots would spawn two `opencode serve`.
     */
    private val bootMutex = kotlinx.coroutines.sync.Mutex()

    private val baseUrl: String get() = "http://127.0.0.1:$activePort${prefix ?: ""}"

    override suspend fun boot(): Result<Unit> = withContext(Dispatchers.IO) {
        bootMutex.withLock {
            runCatching {
                password = vault.get(VaultKeys.OPENCODE_SERVER_PASSWORD)
                    ?: error("opencode server password missing from vault")
                val secrets = readProviderSecrets()
                providerConfigNote = syncProviderConfig(secrets)
                sharedBrainNote = syncSharedBrain()
                ensureServe(
                    extraEnv = ProviderConfigSync.providerEnv(secrets) + McpEndpoint.launchEnv(),
                )
                probePrefix()
                lastBootError = null
            }.onFailure { lastBootError = it.message ?: it::class.java.simpleName }
        }
    }

    /**
     * P0-4: `listModels`/`newSession`/`send` auto-boot instead of
     * throwing `IllegalStateException: opencode adapter not booted (no
     * cached path prefix)` — the exact on-device banner. On failure the
     * error carries the REAL serve stderr tail for the UI.
     */
    private suspend fun ensureBooted() {
        if (prefix != null) return
        val result = boot()
        if (result.isFailure) {
            val log = synchronized(serveLog) { serveLog.toString().take(600) }
            val reason = result.exceptionOrNull()?.message ?: "unknown boot failure"
            error(
                if (log.isEmpty()) "opencode serve boot failed: $reason"
                else "opencode serve boot failed: $reason | stderr: $log",
            )
        }
    }

    /** Snapshot of every provider secret the settings UI can write. */
    private suspend fun readProviderSecrets(): Map<String, String> {
        val values = LinkedHashMap<String, String>()
        for (key in VaultKeys.PROVIDER_KEYS) {
            val value = vault.get(key)
            if (!value.isNullOrBlank()) values[key] = value
        }
        return values
    }

    /**
     * Non-destructive `provider` merge into opencode.json, in-container.
     * Failure never blocks boot (env keys still cover the built-in
     * providers) — but it is recorded and surfaced through [health].
     */
    private suspend fun syncProviderConfig(secrets: Map<String, String>): String {
        val block = ProviderConfigSync.providerBlock(secrets)
        if (!ProviderConfigSync.hasEntries(block)) return "provider config: unchanged"
        return try {
            val payload = ProviderConfigSync.mergePayload(block)
            val result = ContainerRunner(paths).sh(
                engine = engine,
                script = ProviderConfigSync.mergeScript(),
                timeoutMs = CONFIG_SYNC_TIMEOUT_MS,
                extraEnv = mapOf("KUBE_PROVIDER_JSON" to payload),
            )
            when {
                !result.succeeded ->
                    "provider config: merge failed (exit ${result.exitCode})"
                ProviderConfigSync.MERGED_MARKER in result.output ->
                    "provider config: merged"
                ProviderConfigSync.CORRUPT_MARKER in result.output ->
                    "provider config: skipped (corrupt file left untouched)"
                else -> "provider config: merge produced no marker"
            }
        } catch (error: Exception) {
            "provider config: ${error.message ?: error::class.java.simpleName}"
        }
    }

    /** M4 shared brain: skills symlinks + MCP config merge/mirror. */
    private suspend fun syncSharedBrain(): String {
        val report = runCatching {
            SharedBrainSync.sync(
                runner = ContainerRunner(paths),
                engine = engine,
                mcpUrl = McpEndpoint.url,
                mcpToken = McpEndpoint.token,
            )
        }.getOrElse {
            return "shared brain: ${it.message ?: it::class.java.simpleName}"
        }
        return "shared brain: ${report.skills} · ${report.brain}"
    }

    private suspend fun ensureServe(extraEnv: Map<String, String> = emptyMap()) {
        val existing = serveProcess
        if (existing != null && existing.isAlive) return
        // P1.1: clear stale serves FIRST (they hold 4096), then probe —
        // 4096 when free, an OS-assigned loopback port otherwise.
        runCatching { killStaleServes() }
        val chosen = pickServePort()
        activePort = chosen
        val command = SandboxCommand.opencodeServe(
            paths = paths,
            engine = engine,
            port = chosen,
            username = OpenCodeProtocol.USERNAME,
            password = password,
            extraEnv = extraEnv,
        )
        val process = spawn(command)
        // Drain stderr AND stdout on daemon threads so health()/banner can
        // quote the REAL serve output when boot fails (P0-4: the device
        // only ever showed the derived "not booted" exception).
        fun drain(stream: java.io.InputStream, label: String) {
            Thread {
                try {
                    stream.bufferedReader().use { reader: BufferedReader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            synchronized(serveLog) {
                                if (serveLog.length < 8_000) serveLog.appendLine(line)
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Stream closed when the process dies — log captured.
                }
            }.apply { isDaemon = true; name = label }.start()
        }
        drain(process.errorStream, "opencode-serve-stderr")
        drain(process.inputStream, "opencode-serve-stdout")
        serveProcess = process
    }

    /**
     * P1.1: preferred port when it binds right now, otherwise an
     * OS-assigned loopback port. `ServerSocket(0)` binds in the
     * constructor — start UNBOUND (no-arg) and bind exactly once (the
     * `KubedroidMcpHost` "Already bound" lesson). Same network namespace
     * as the container (proot/shroot never isolate loopback), so a host
     * probe proves what `opencode serve` can bind inside the guest.
     */
    internal fun pickServePort(): Int {
        try {
            java.net.ServerSocket().use { probe ->
                probe.reuseAddress = true
                probe.bind(java.net.InetSocketAddress("127.0.0.1", port))
                return port
            }
        } catch (_: java.net.BindException) {
            // Occupied by a process the kill could not reap — fall through.
        }
        return java.net.ServerSocket().use { probe ->
            probe.reuseAddress = true
            probe.bind(java.net.InetSocketAddress("127.0.0.1", 0))
            probe.localPort
        }
    }

    private suspend fun probePrefix() {
        val headers = OpenCodeProtocol.authHeaders(password)
        var lastStatus = "no response"
        repeat(BOOT_RETRIES) { attempt ->
            val unprefixed = runCatching {
                transport.get("http://127.0.0.1:$activePort/global/health", headers)
            }.getOrNull()
            val prefixed = runCatching {
                transport.get("http://127.0.0.1:$activePort/api/global/health", headers)
            }.getOrNull()
            val picked = OpenCodeProtocol.pickPrefix(unprefixed, prefixed)
            if (picked != null) {
                prefix = picked
                return
            }
            // P1.5-b1: keep the Content-Type in the diagnostic — an HTML
            // SPA `200` is exactly what must NOT count as healthy.
            lastStatus = "health " +
                (unprefixed?.let { "${it.status} ${it.contentType}" } ?: "err") +
                "/" + (prefixed?.let { "${it.status} ${it.contentType}" } ?: "err")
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
        ensureBooted()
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
        val live = if (merged.isEmpty()) {
            emptyList()
        } else {
            OpenCodeProtocol.parseModels(JsonObject(merged))
        }
        // P0-4: OpenCode ALWAYS ships the no-login Free catalog — live
        // endpoint models first, the fetched free catalog merged in as
        // the guaranteed fallback (deduped by provider/id).
        val free = runCatching { FreeModelCatalog.fetch() }.getOrDefault(emptyList())
        if (live.isEmpty() && free.isEmpty()) {
            error("opencode model endpoints returned no data")
        }
        val out = LinkedHashMap<String, ModelRef>()
        for (model in live) out.putIfAbsent("${model.provider}/${model.id}", model)
        for (model in free) out.putIfAbsent("${model.provider}/${model.id}", model)
        out.values.toList()
    }

    override suspend fun newSession(projectDir: String): String = withContext(Dispatchers.IO) {
        ensureBooted()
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
        // P0-4: a prompt auto-boots the serve instead of failing with
        // "no cached path prefix" — boot errors surface with the REAL
        // serve stderr tail.
        try {
            ensureBooted()
        } catch (error: Exception) {
            emit(
                AgentEvent.Failed(
                    code = "opencode_boot",
                    detail = error.message ?: error::class.java.simpleName,
                    retryable = true,
                ),
            )
            return@flow
        }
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

        // v2.5.1 contract (verified against openapi.json + shipped binary):
        // agent and model are their own strict endpoints; the prompt itself
        // takes exactly {"text": ...}. Any failure here is surfaced with a
        // precise code — a wrong key would400 on device, never silently drop
        // the user's model/mode selection.
        suspend fun select(path: String, body: String, code: String) {
            val post = runCatching {
                transport.post("$baseUrl/session/$sessionId$path", headers, body)
            }.getOrElse { error ->
                emit(
                    AgentEvent.Failed(
                        code = "${code}_post",
                        detail = error.message ?: error::class.java.simpleName,
                        retryable = true,
                    ),
                )
                throw AbortFlow()
            }
            if (post.status !in 200..299) {
                emit(
                    AgentEvent.Failed(
                        code = "${code}_http_${post.status}",
                        detail = post.body.take(500),
                        retryable = post.status >= 500,
                    ),
                )
                throw AbortFlow()
            }
        }

        try {
            select("/agent", OpenCodeProtocol.agentBody(mode), "agent")
            if (model != null) {
                select("/model", OpenCodeProtocol.modelBody(model, effort), "model")
            }
        } catch (abort: AbortFlow) {
            return@flow
        }

        val body = OpenCodeProtocol.promptBody(text)
        val post = runCatching {
            transport.post("$baseUrl/session/$sessionId/prompt", headers, body)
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
            // openapi.json@v2.5.1: POST /api/session/{sessionID}/interrupt
            // ("Interrupt session execution") — there is no /abort route.
            val result = transport.post("$baseUrl/session/$sessionId/interrupt", headers, "{}")
            if (result.status !in 200..299) {
                error("interrupt HTTP ${result.status}: ${result.body.take(200)}")
            }
        }.onFailure {
            // Surface, never swallow: the caller's flow is being cancelled anyway,
            // but health() must reflect a failed abort.
            lastBootError = "abort failed: ${it.message}"
        }
    }

    override suspend fun compact(sessionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            ensureBooted()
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
            transport.get("http://127.0.0.1:$activePort$p/global/health", headers)
        }.getOrNull() ?: return@withContext Health.Down("health endpoint unreachable")
        if (result.status !in 200..299) {
            return@withContext Health.Down("health HTTP ${result.status}")
        }
        val version = runCatching {
            json.parseToJsonElement(result.body).jsonObject.string("version")
        }.getOrNull() ?: "unknown"
        val notes = listOfNotNull(providerConfigNote, sharedBrainNote)
            .filter { it.isNotBlank() }
        Health.Up(if (notes.isEmpty()) version else version + " · " + notes.joinToString(" · "))
    }

    override suspend fun shutdown() = withContext(Dispatchers.IO) {
        serveProcess?.let { process ->
            process.destroy()
            if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        serveProcess = null
        prefix = null
    }

    private fun requirePrefixOrNull(): String? = prefix

    private fun JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.let {
            if (it.isString) it.content else null
        }

    /** Flow-internal control signal: a selection call already emitted Failed. */
    private class AbortFlow : Exception()

    private companion object {
        const val BOOT_RETRIES = 20
        const val BOOT_RETRY_DELAY_MS = 500L
        const val CONFIG_SYNC_TIMEOUT_MS = 15_000L
    }
}
