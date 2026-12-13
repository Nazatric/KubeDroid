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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * `opencode serve` over HTTP + SSE (RESEARCH §5a, ARCHITECTURE §5).
 *
 * Boot spawns the server inside the Linux sandbox (never on the Android
 * host), probes the real JSON routes from openapi.json@v2.5.1 (see
 * [OpenCodeProtocol.healthProbePaths]) under both mounts once, and
 * caches the winning prefix. Every failure is a [Result] or an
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

    /** P1.6-b2: calm boot status for the header pill (null when idle). */
    private val _bootNote = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    override fun bootNoteFlow(): kotlinx.coroutines.flow.StateFlow<String?> = _bootNote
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
            // P1.6-b2: a calm header pill while the container warms up —
            // never a red banner for an expected 10-15s cold start.
            _bootNote.value = "Starting OpenCode..."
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
                .also { _bootNote.value = null }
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
        // P1.6-b2 (device `81ed0d0`): cold `opencode serve` needs 10-15s
        // on this phone; the old 20 x 500ms budget died first. Probe for a
        // fixed WALL-CLOCK budget with a 300-500ms backoff while the child
        // is alive, and fail fast the moment the child exits.
        val deadline = System.currentTimeMillis() + BOOT_BUDGET_MS
        var attempt = 0
        var lastStatus = "no response"
        while (true) {
            attempt++
            // P1.6 device (POCO X7 Pro, serve v2.5.1): `/global/health`
            // does NOT exist in openapi.json — unprefixed it hits the SPA
            // catch-all (`200 text/html`), prefixed it 404s. Probe only
            // documented GET routes that verifiably answer
            // `200 application/json` (OpenCodeProtocol.healthProbePaths)
            // under BOTH mounts; pickPrefix rejects non-JSON answers.
            var picked: String? = null
            val statuses = mutableListOf<String>()
            for (path in OpenCodeProtocol.healthProbePaths) {
                val unprefixed = runCatching {
                    transport.get("http://127.0.0.1:$activePort$path", headers)
                }.getOrNull()
                val prefixed = runCatching {
                    transport.get("http://127.0.0.1:$activePort/api$path", headers)
                }.getOrNull()
                statuses += "$path " +
                    (unprefixed?.let { "${it.status} ${it.contentType}" } ?: "err") + "/" +
                    (prefixed?.let { "${it.status} ${it.contentType}" } ?: "err")
                picked = OpenCodeProtocol.pickPrefix(unprefixed, prefixed)
                if (picked != null) break
            }
            if (picked != null) {
                prefix = picked
                return
            }
            // P1.5-b1: keep the Content-Type in the diagnostic — an HTML
            // SPA `200` is exactly what must NOT count as healthy.
            lastStatus = "health " + statuses.joinToString(" ")
            val alive = serveProcess?.isAlive == true
            if (!alive) {
                val log = synchronized(serveLog) { serveLog.toString().take(600) }
                error("opencode serve exited during boot ($lastStatus); stderr: $log")
            }
            if (System.currentTimeMillis() >= deadline) {
                val log = synchronized(serveLog) { serveLog.toString().take(600) }
                error("opencode health probe failed after $attempt tries / " +
                    "${BOOT_BUDGET_MS / 1_000}s budget ($lastStatus); stderr: $log")
            }
            val backoff = (BOOT_RETRY_MIN_MS + attempt * BOOT_RETRY_STEP_MS)
                .coerceAtMost(BOOT_RETRY_MAX_MS)
            Thread.sleep(backoff)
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
            val element = runCatching {
                OpenCodeProtocol.unwrapData(json.parseToJsonElement(result.body))
            }.getOrNull() ?: continue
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
        val parsed = runCatching {
            OpenCodeProtocol.unwrapData(json.parseToJsonElement(result.body)).jsonObject
        }.getOrNull()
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
        files: List<String>,
    ): Flow<AgentEvent> = channelFlow {
        // P0-4: a prompt auto-boots the serve instead of failing with
        // "no cached path prefix" — boot errors surface with the REAL
        // serve stderr tail.
        try {
            ensureBooted()
        } catch (error: Exception) {
            send(
                AgentEvent.Failed(
                    code = "opencode_boot",
                    detail = error.message ?: error::class.java.simpleName,
                    retryable = true,
                ),
            )
            return@channelFlow
        }
        if (prefix == null) {
            send(
                AgentEvent.Failed(
                    code = "opencode_not_booted",
                    detail = "server handshake has not succeeded — call boot() first",
                    retryable = true,
                ),
            )
            return@channelFlow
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
                send(
                    AgentEvent.Failed(
                        code = "${code}_post",
                        detail = error.message ?: error::class.java.simpleName,
                        retryable = true,
                    ),
                )
                throw AbortFlow()
            }
            if (post.status !in 200..299) {
                send(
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
            return@channelFlow
        }

        // P0-1 (device `81ed0d0` "hi" -> empty reply): the v2.5.1 event
        // bus drops events raised during disconnection (openapi: "events
        // during disconnection are missed"), and the first frame is
        // server.connected by contract. Connect /event and wait for the
        // handshake BEFORE the prompt — never after it.
        val mapper = OpenCodeEventMapper(json)
        val sseParser = SseParser()
        val handshake = CompletableDeferred<Unit>()
        val prompted = CompletableDeferred<Unit>()
        val terminal = CompletableDeferred<Unit>()
        val sseJob = launch {
            try {
                transport.sseLines("$baseUrl/event", headers).collect { line ->
                    val frame = sseParser.feed(line) ?: return@collect
                    handshake.complete(Unit)
                    for (event in mapper.map(frame, sessionId)) {
                        send(event)
                        if (event is AgentEvent.Completed || event is AgentEvent.Failed) {
                            terminal.complete(Unit)
                        }
                    }
                }
                val tail = sseParser.end()
                if (tail != null) {
                    for (event in mapper.map(tail, sessionId)) {
                        send(event)
                        if (event is AgentEvent.Completed || event is AgentEvent.Failed) {
                            terminal.complete(Unit)
                        }
                    }
                }
                // A stream that dies before/without a terminal event is a
                // visible failure, never a silent hang — but wait for the
                // prompt outcome first so ordering stays Started -> error.
                prompted.await()
                if (!terminal.isCompleted) {
                    send(
                        AgentEvent.Failed(
                            code = "sse_closed",
                            detail = "event stream closed before session.idle",
                            retryable = true,
                        ),
                    )
                    terminal.complete(Unit)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!terminal.isCompleted) {
                    send(
                        AgentEvent.Failed(
                            code = "sse",
                            detail = error.message ?: error::class.java.simpleName,
                            retryable = true,
                        ),
                    )
                    terminal.complete(Unit)
                }
            }
        }
        // Grace for the documented first frame; a dead /event path just
        // falls through — the prompt below still surfaces its own errors.
        withTimeoutOrNull(SSE_HANDSHAKE_TIMEOUT_MS) { handshake.await() }

        val body = OpenCodeProtocol.promptBody(text, files)
        val post = runCatching {
            transport.post("$baseUrl/session/$sessionId/prompt", headers, body)
        }.getOrElse { error ->
            sseJob.cancel()
            send(
                AgentEvent.Failed(
                    code = "prompt_post",
                    detail = error.message ?: error::class.java.simpleName,
                    retryable = true,
                ),
            )
            return@channelFlow
        }
        if (post.status !in 200..299) {
            sseJob.cancel()
            send(
                AgentEvent.Failed(
                    code = "prompt_http_${post.status}",
                    detail = post.body.take(500),
                    retryable = post.status >= 500,
                ),
            )
            return@channelFlow
        }
        send(AgentEvent.Started(sessionId))
        prompted.complete(Unit)
        // The turn ends on session.idle / execution.failed (mapper) or a
        // dead stream — never keep the caller waiting on an open socket.
        terminal.await()
        sseJob.cancel()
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
        // P1.6 device: no `/global/health` route exists — status the
        // real JSON routes under the cached prefix (see healthProbePaths).
        var result: ai.kubedroid.core.agentbridge.HttpResult? = null
        var down = "health endpoint unreachable"
        for (path in OpenCodeProtocol.healthProbePaths) {
            val r = runCatching {
                transport.get("http://127.0.0.1:$activePort$p$path", headers)
            }.getOrNull()
            if (r != null && r.status in 200..299 && OpenCodeProtocol.isJsonResponse(r)) {
                result = r
                break
            }
            if (r != null) down = "health $path HTTP ${r.status} ${r.contentType}"
        }
        val ok = result ?: return@withContext Health.Down(down)
        val version = runCatching {
            OpenCodeProtocol.unwrapData(json.parseToJsonElement(ok.body)).jsonObject.string("version")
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
        /** P1.6-b2: wall-clock health-probe budget (device warm-up ~10-15s). */
        const val BOOT_BUDGET_MS = 45_000L

        /** v2.5.1: first /event frame (server.connected) arrives immediately. */
        const val SSE_HANDSHAKE_TIMEOUT_MS = 1_500L
        const val BOOT_RETRY_MIN_MS = 300L
        const val BOOT_RETRY_STEP_MS = 25L
        const val BOOT_RETRY_MAX_MS = 500L
        const val CONFIG_SYNC_TIMEOUT_MS = 15_000L
    }
}
