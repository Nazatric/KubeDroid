package ai.kubedroid.core.mcpserver

import ai.kubedroid.core.sandbox.ContainerCommand
import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.SandboxCommand
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.BufferedReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Non-destructive live MCP probe for the Ecosystem Inspector: real
 * JSON-RPC `initialize` + `tools/list` against both HTTP/SSE and stdio
 * servers, 8s budget, exact error text preserved.
 *
 * HTTP probes run **inside the container** (`curl`) so `127.0.0.1` targets
 * resolve against the container's loopback — which is the Android loopback
 * too (neither engine creates a network namespace). Header/payload values
 * travel as environment variables: config content never becomes shell code.
 */
object McpProbe {

    const val DEFAULT_TIMEOUT_MS = 8_000L
    const val PROTOCOL_VERSION = "2025-06-18"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    data class ProbeResult(
        val ok: Boolean,
        val tools: List<String> = emptyList(),
        val latencyMs: Long = 0,
        val error: String? = null,
        val serverInfo: String? = null,
    )

    /** Exec abstraction: run a container script with env, get stdout. */
    fun interface Exec {
        suspend fun sh(script: String, env: Map<String, String>): String
    }

    /** Container-backed exec for production callers. */
    fun containerExec(paths: SandboxPaths, engine: EngineChoice): Exec {
        val runner = ContainerRunner(paths)
        return Exec { script, env ->
            val result = runner.sh(engine, script, DEFAULT_TIMEOUT_MS, extraEnv = env)
            if (!result.succeeded) {
                throw IllegalStateException(
                    "probe command failed (exit ${result.exitCode}): ${result.output.take(400)}",
                )
            }
            result.output
        }
    }

    /**
     * Session-aware HTTP probe (P0-5): `initialize` → capture the
     * `Mcp-Session-Id` response header (case-insensitive) →
     * `notifications/initialized` → `tools/list`, the last two WITH the
     * session header plus `MCP-Protocol-Version`. Ktor's
     * `mcpStreamableHttp` is session-stateful: without the session id the
     * server answers `{"code":-32000,"message":"Bad Request: Server not
     * initialized"}` on tools/list. Accepts plain JSON and SSE (`data:`)
     * bodies behind the `-i` header block. [authHeader] is the full
     * `Authorization: …` header value (or null).
     */
    suspend fun probeHttp(
        exec: Exec,
        url: String,
        authHeader: String? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): ProbeResult {
        // Device: `curl: (3) URL rejected: ...` — a blank or non-http
        // URL must fail HERE with a readable error, never reach curl.
        val target = url.trim()
        if (!target.startsWith("http://") && !target.startsWith("https://")) {
            return ProbeResult(
                ok = false,
                latencyMs = 0L,
                error = "invalid MCP url (need http/https): ${url.take(120)}",
            )
        }
        return probeHttpValidated(exec, target, authHeader, timeoutMs)
    }

    private suspend fun probeHttpValidated(
        exec: Exec,
        url: String,
        authHeader: String?,
        timeoutMs: Long,
    ): ProbeResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val seconds = timeoutSecondsFor(timeoutMs)
        fun env(session: String, body: String): Map<String, String> = mapOf(
            "KUBE_PROBE_URL" to url,
            "KUBE_PROBE_AUTH" to (authHeader ?: ""),
            "KUBE_PROBE_SESSION" to session,
            "KUBE_RPC_BODY" to body,
        )
        try {
            val initBody = rpcBody(
                id = 1,
                method = "initialize",
                params = JsonObject(
                    mapOf(
                        "protocolVersion" to json.parseToJsonElement("\"$PROTOCOL_VERSION\""),
                        "capabilities" to JsonObject(emptyMap()),
                        "clientInfo" to JsonObject(
                            mapOf(
                                "name" to json.parseToJsonElement("\"kubedroid-inspector\""),
                                "version" to json.parseToJsonElement("\"1.0.0\""),
                            ),
                        ),
                    ),
                ),
            )
            val initOut = exec.sh(curlScript(seconds), env(session = "", body = initBody))
            val initStatus = parseHttpStatus(initOut)
            val initResponse = parseHttpBody(initOut)
                ?: return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "initialize: no JSON in response: ${initOut.take(300)}",
                )
            if (initStatus != null && initStatus !in 200..299) {
                return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "initialize HTTP $initStatus: ${initOut.take(400)}",
                )
            }
            val error = initResponse["error"]
            if (error is JsonObject) {
                return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "initialize rejected: ${error.toString().take(400)}",
                )
            }
            val serverInfo = initResponse["result"]?.jsonObjectOrNull
                ?.get("serverInfo")?.jsonObjectOrNull
                ?.let { info ->
                    listOf("name", "version").mapNotNull { k ->
                        (info[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    }.joinToString(" ")
                }

            // P0-5: the session id the server handed us — every follow-up
            // request must echo it or stateless-looking calls get -32000.
            val sessionId = parseSessionId(initOut) ?: ""

            // Best effort: the initialized notification. A stateless server
            // ignores it; a session-stateful one requires it before
            // tools/list. Its body/headers are never the gate — tools/list
            // below is.
            val notifStatus = runCatching {
                val notifOut = exec.sh(
                    curlScript(seconds),
                    env(session = sessionId, body = rpcNotification("notifications/initialized")),
                )
                parseHttpStatus(notifOut)
            }.getOrNull()

            val listOut = exec.sh(
                curlScript(seconds),
                env(session = sessionId, body = rpcBody(id = 2, method = "tools/list")),
            )
            val notifNote = notifStatus?.takeIf { it !in 200..299 }
                ?.let { " (notifications/initialized HTTP $it)" }
                ?: ""
            val listStatus = parseHttpStatus(listOut)
            val listResponse = parseHttpBody(listOut)
                ?: return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "tools/list: no JSON in response: ${listOut.take(300)}$notifNote",
                    serverInfo = serverInfo,
                )
            if (listStatus != null && listStatus !in 200..299) {
                return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "tools/list HTTP $listStatus: ${listOut.take(400)}$notifNote",
                    serverInfo = serverInfo,
                )
            }
            val listError = listResponse["error"]
            if (listError is JsonObject) {
                return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "tools/list rejected: ${listError.toString().take(400)}$notifNote",
                    serverInfo = serverInfo,
                )
            }
            val tools = listResponse["result"]?.jsonObjectOrNull
                ?.get("tools")?.let { it as? kotlinx.serialization.json.JsonArray }
                ?.mapNotNull { entry ->
                    (entry as? JsonObject)?.get("name")
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                }
                ?: emptyList()
            ProbeResult(
                ok = true,
                tools = tools,
                latencyMs = System.currentTimeMillis() - started,
                serverInfo = serverInfo,
            )
        } catch (error: Exception) {
            ProbeResult(
                ok = false,
                latencyMs = System.currentTimeMillis() - started,
                error = error.message ?: error::class.java.simpleName,
            )
        }
    }

    /**
     * Spawn the stdio MCP command inside the container, write initialize +
     * tools/list to stdin, collect stdout for [timeoutMs], parse by id.
     * [start] is injectable so unit tests can point at a local fake server.
     */
    suspend fun probeStdio(
        start: (command: List<String>) -> Process,
        command: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): ProbeResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        var process: Process? = null
        try {
            val processStart = start(listOf("sh", "-c", command))
            process = processStart
            processStart.outputStream.buffered().use { stdin ->
                stdin.write((rpcBody(1, "initialize") + "\n").toByteArray())
                stdin.write((rpcBody(2, "tools/list") + "\n").toByteArray())
                stdin.flush()
            }
            val lines = mutableListOf<String>()
            val deadline = System.currentTimeMillis() + timeoutMs
            BufferedReader(processStart.inputStream.bufferedReader()).use { reader ->
                while (System.currentTimeMillis() < deadline) {
                    if (!processStart.isAlive && !reader.ready()) break
                    if (reader.ready()) {
                        val line = reader.readLine() ?: break
                        lines += line
                        if (lines.size >= 2) break
                    } else {
                        Thread.sleep(20)
                    }
                }
            }
            val responses = lines.mapNotNull { line ->
                runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull()
            }
            val init = responses.firstOrNull { (it["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "1" }
            if (init == null) {
                return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "no initialize response: ${lines.joinToString(" ").take(400)}" +
                        stderrSuffix(processStart),
                )
            }
            if (init["error"] is JsonObject) {
                return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "initialize rejected: ${init["error"].toString().take(400)}",
                )
            }
            val list = responses.firstOrNull { (it["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "2" }
            val tools = list?.get("result")?.jsonObjectOrNull
                ?.get("tools")?.let { it as? kotlinx.serialization.json.JsonArray }
                ?.mapNotNull { entry ->
                    (entry as? JsonObject)?.get("name")
                        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                }
                ?: emptyList()
            if (list == null) {
                return@withContext ProbeResult(
                    ok = false,
                    latencyMs = System.currentTimeMillis() - started,
                    error = "no tools/list response${stderrSuffix(processStart)}",
                )
            }
            ProbeResult(
                ok = true,
                tools = tools,
                latencyMs = System.currentTimeMillis() - started,
            )
        } catch (error: Exception) {
            ProbeResult(
                ok = false,
                latencyMs = System.currentTimeMillis() - started,
                error = error.message ?: error::class.java.simpleName,
            )
        } finally {
            process?.let { p ->
                if (p.isAlive) {
                    p.destroy()
                    if (!p.waitFor(1, TimeUnit.SECONDS)) p.destroyForcibly()
                }
            }
        }
    }

    /** Container command builder for stdio probes (production wiring). */
    fun containerStart(paths: SandboxPaths, engine: EngineChoice): (List<String>) -> Process =
        { command ->
            SandboxCommand.inEngine(paths, engine, command).processBuilder.start()
        }

    // --------------------------------------------------------------- internals

    internal fun rpcBody(id: Int, method: String, params: JsonObject? = null): String =
        buildString {
            append("{\"jsonrpc\":\"2.0\",\"id\":").append(id)
            append(",\"method\":\"").append(method).append('"')
            if (params != null) {
                append(",\"params\":").append(params.toString())
            }
            append('}')
        }

    /** JSON-RPC notification (no id) — `notifications/initialized`. */
    internal fun rpcNotification(method: String): String =
        "{\"jsonrpc\":\"2.0\",\"method\":\"$method\"}"

    /** First `HTTP/1.x 200 OK` status line of a `curl -i` block, if any. */
    internal fun parseHttpStatus(raw: String): Int? {
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("HTTP/")) {
                return trimmed.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull()
            }
        }
        return null
    }

    /** Case-insensitive `Mcp-Session-Id` response header (P0-5). */
    internal fun parseSessionId(raw: String): String? {
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("Mcp-Session-Id:", ignoreCase = true)) {
                return trimmed.substringAfter(':').trim().takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    /** Default probe budget as whole seconds — ASCII digits only. */
    const val DEFAULT_TIMEOUT_SECONDS: Int = 8

    /**
     * curl with fixed flags; auth/body/url only ever arrive via env.
     *
     * Device bug: `-m "$KUBE_CURL_TIMEOUT"` reached curl with an empty
     * value (`curl: option -m: expected a proper numerical parameter`,
     * exit 2) because the env var did not survive the exec plumbing.
     * The timeout is now a baked ASCII integer literal inside the script
     * — `-m` can never see an empty or locale-formatted value again.
     */
    fun curlScript(timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS): String {
        val seconds = timeoutSecondsFor(timeoutMs = timeoutSeconds * 1000L)
        // ONE curl invocation; optional auth/session headers append via
        // POSIX `set --` (no bash arrays — the container shell may be
        // toybox/mksh). `-i` keeps the response headers so the probe can
        // capture `Mcp-Session-Id` and the HTTP status. Secrets travel
        // ONLY through env vars, never into the script text.
        return """
        set -e
        [ -n "${'$'}KUBE_PROBE_URL" ] || exit 64
        set -- -sS -i -m $seconds -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream'
        if [ -n "${'$'}KUBE_PROBE_AUTH" ]; then
          set -- "${'$'}@" -H "${'$'}KUBE_PROBE_AUTH"
        fi
        if [ -n "${'$'}KUBE_PROBE_SESSION" ]; then
          set -- "${'$'}@" -H "Mcp-Session-Id: ${'$'}KUBE_PROBE_SESSION" -H "MCP-Protocol-Version: $PROTOCOL_VERSION"
        fi
        curl "${'$'}@" -d "${'$'}KUBE_RPC_BODY" "${'$'}KUBE_PROBE_URL"
    """.trimIndent()
    }

    /** Whole seconds for a millisecond budget: 1..600, ASCII digits only. */
    internal fun timeoutSecondsFor(timeoutMs: Long): Int =
        (timeoutMs / 1000).coerceIn(1, 600).toInt()

    /**
     * Extract the JSON-RPC payload from a curl body: plain JSON, or the
     * first `data:` line of an SSE stream. Trailing HTTP-code noise from
     * `-w` is not used — status failures surface as curl errors instead.
     */
    internal fun parseHttpBody(raw: String): JsonObject? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        // SSE: concatenate data: lines per event; first parsable wins.
        if (text.contains("data:")) {
            for (line in text.lineSequence()) {
                val payload = line.removePrefix("data:").trim()
                if (payload.isEmpty() || payload == "[DONE]") continue
                runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull()?.let {
                    return it
                }
            }
            return null
        }
        // Plain body: first balanced JSON object (curl may append a status line).
        val start = text.indexOf('{')
        if (start < 0) return null
        return runCatching { json.parseToJsonElement(text.substring(start)).jsonObject }
            .getOrNull()
    }

    private fun stderrSuffix(process: Process): String {
        // Never block on a still-running process's stderr.
        if (process.isAlive) return " (process still running at deadline)"
        val err = runCatching {
            process.errorStream.bufferedReader().use { it.readText() }.take(300)
        }.getOrDefault("")
        return if (err.isBlank()) "" else " stderr: $err"
    }

    private val kotlinx.serialization.json.JsonElement.jsonObjectOrNull: JsonObject?
        get() = this as? JsonObject
}
