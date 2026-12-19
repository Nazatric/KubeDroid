package dev.nazatric.kubedroid.agent.acp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class AcpClientSession(
    private val transport: AcpTransport,
    private val scope: CoroutineScope,
    private val requestHandler: AcpClientRequestHandler = AcpClientRequestHandler { null },
    private val codec: AcpJsonRpcCodec = AcpJsonRpcCodec(),
    private val responseTimeoutMillis: Long = 120_000,
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) : AutoCloseable {
    private val mutableState = MutableStateFlow<AcpConnectionState>(AcpConnectionState.DISCONNECTED)
    val state = mutableState.asStateFlow()
    private val mutableEvents = MutableSharedFlow<AcpEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<AcpEvent> = mutableEvents.asSharedFlow()
    private val requestIds = AtomicLong(1)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<AcpInboundFrame.Response>>()
    private val permissionIds = ConcurrentHashMap<String, kotlinx.serialization.json.JsonElement>()
    private val handshakeDiagnostics = mutableListOf<String>()
    private val frameTrace = ArrayDeque<String>(MAX_TRACE_FRAMES)
    @Volatile private var promptHadText = false
    @Volatile private var lastTurnActivityAt = 0L
    @Volatile private var activeAgentName = "Agent"
    private var readerJob: Job? = null
    @Volatile private var sessionId: String? = null
    @Volatile private var availableModelIds: Set<String> = emptySet()
    @Volatile private var manuallyClosed = false

    suspend fun connect(cwd: String, mcpServers: List<McpServerConfig> = emptyList()): AcpSessionDescription {
        manuallyClosed = false
        updateState(AcpConnectionState.CONNECTING)
        handshakeDiagnostics.clear()
        synchronized(frameTrace) { frameTrace.clear() }
        readerJob = scope.launch { readIncoming() }
        try {
            val initialized = requestResult("initialize", codec.encodeInitialize(nextId())).jsonObjectOrNull()
            val info = initialized?.get("serverInfo") ?: initialized?.get("agentInfo")
            activeAgentName = info?.jsonObjectOrNull()?.string("name")?.take(80)?.ifBlank { "Agent" } ?: "Agent"
            mutableEvents.emit(AcpEvent.Initialized(
                agentName = info?.jsonObjectOrNull()?.string("name"),
                agentVersion = info?.jsonObjectOrNull()?.string("version"),
                protocolVersion = initialized?.int("protocolVersion") ?: 1,
            ))
            val created = try {
                requestResult("session/new", codec.encodeSessionNew(nextId(), cwd, mcpServers))
            } catch (timeout: TimeoutCancellationException) {
                if (mcpServers.none { it.enabled }) throw timeout
                requestResult("session/new", codec.encodeSessionNew(nextId(), cwd, emptyList()))
            } catch (failure: Exception) {
                if (failure is CancellationException || mcpServers.none { it.enabled }) throw failure
                requestResult("session/new", codec.encodeSessionNew(nextId(), cwd, emptyList()))
            }
            val description = codec.parseSessionDescription(created)
                ?: error("The agent did not create a session")
            sessionId = description.sessionId
            availableModelIds = description.availableModels.map { it.id }.toSet()
            updateState(AcpConnectionState.READY)
            mutableEvents.emit(AcpEvent.SessionReady(
                sessionId = description.sessionId,
                availableModels = description.availableModels,
                availableModes = description.availableModes,
                currentModelId = description.currentModelId,
                currentModeId = description.currentModeId,
            ))
            return description
        } catch (timeout: TimeoutCancellationException) {
            val detail = diagnosticText("Handshake timed out")
            fail("The agent took too long to respond", detail)
            throw IllegalStateException(detail, timeout)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val detail = diagnosticText(failure.message ?: "Handshake failed")
            fail("Could not connect to this agent", detail)
            throw IllegalStateException(detail, failure)
        }
    }

    suspend fun sendPrompt(text: String) {
        val currentSession = sessionId ?: error("Agent session is not ready")
        require(text.isNotBlank())
        promptHadText = false
        lastTurnActivityAt = clockMillis()
        updateState(AcpConnectionState.BUSY)
        val watchdogJob = scope.launch {
            while (mutableState.value == AcpConnectionState.BUSY) {
                kotlinx.coroutines.delay(WATCHDOG_CHECK_MILLIS)
                val idleMillis = clockMillis() - lastTurnActivityAt
                if (idleMillis >= WATCHDOG_IDLE_MILLIS && mutableState.value == AcpConnectionState.BUSY) {
                    val stderr = transport.stderrTail(8).joinToString(" ").lowercase()
                    val hint = when {
                        "rate limit" in stderr || "429" in stderr -> "The service may be rate limiting requests."
                        "auth" in stderr || "unauthorized" in stderr || "401" in stderr -> "The agent may need you to sign in again."
                        "error" in stderr || "failed" in stderr -> stderr.take(180).ifBlank { "The agent reported an error." }
                        else -> "The agent has not sent a response yet. Check its connection or account."
                    }
                    mutableEvents.emit(AcpEvent.Watchdog(activeAgentName, hint, diagnosticDetails("No ACP activity for ${idleMillis / 1000} seconds", maxFrames = 15)))
                    break
                }
            }
        }
        try {
            val promptResponse = request("session/prompt", codec.encodeSessionPrompt(nextId(), currentSession, text))
            promptResponse.error?.let { rpcError ->
                cancelOutstandingPermissions()
                val details = diagnosticDetails(redactedError(rpcError))
                updateState(AcpConnectionState.READY)
                mutableEvents.emit(AcpEvent.TurnFailed(currentSession, "The agent could not finish that message", details))
                return
            }
            val result = promptResponse.result ?: JsonNull
            val stopReason = codec.parsePromptStopReason(result)
            if (stopReason.equals("error", ignoreCase = true) || stopReason.equals("failed", ignoreCase = true)) {
                cancelOutstandingPermissions()
                val details = diagnosticDetails("Agent reported stop reason: $stopReason")
                updateState(AcpConnectionState.READY)
                mutableEvents.emit(AcpEvent.TurnFailed(currentSession, "The agent could not finish that message", details))
                return
            }
            cancelOutstandingPermissions()
            updateState(AcpConnectionState.READY)
            if (!promptHadText) {
                codec.parsePromptResultText(result)?.takeIf(String::isNotBlank)?.let { textResult ->
                    promptHadText = true
                    mutableEvents.emit(AcpEvent.TextChunk(currentSession, textResult))
                }
            }
            val turnWasCancelled = stopReason.equals("cancelled", ignoreCase = true) || stopReason.equals("canceled", ignoreCase = true)
            if (!promptHadText && codec.parsePromptResultText(result).isNullOrBlank() && !turnWasCancelled) {
                val details = diagnosticDetails("Empty assistant turn")
                mutableEvents.emit(AcpEvent.EmptyTurn(currentSession, stopReason, details))
            }
            mutableEvents.emit(AcpEvent.TurnCompleted(currentSession, stopReason))
        } catch (timeout: TimeoutCancellationException) {
            withContext(NonCancellable) { cancelOutstandingPermissions() }
            val details = diagnosticDetails("ACP prompt timed out")
            fail("The agent stopped responding", details)
            mutableEvents.emit(AcpEvent.TurnFailed(currentSession, "The agent stopped responding", details))
            throw IllegalStateException("ACP prompt timed out", timeout)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { cancelOutstandingPermissions() }
            throw cancelled
        } catch (failure: Exception) {
            withContext(NonCancellable) { cancelOutstandingPermissions() }
            val details = diagnosticDetails(failure.message ?: "ACP prompt failed")
            fail("The agent could not finish that message", details)
            mutableEvents.emit(AcpEvent.TurnFailed(currentSession, "The agent could not finish that message", details))
            throw failure
        } finally {
            watchdogJob.cancel()
        }
    }

    suspend fun respondToPermission(requestId: String, optionId: String?) {
        val wireId = permissionIds.remove(requestId) ?: return
        sendTracked(codec.encodePermissionResponse(wireId, optionId))
    }

    suspend fun cancelCurrentTurn() {
        val currentSession = sessionId ?: return
        sendTracked(codec.encodeSessionCancel(currentSession))
    }

    suspend fun setModel(modelId: String): Boolean {
        require(modelId.isNotBlank())
        val currentSession = sessionId ?: return false
        if (modelId !in availableModelIds) return false
        val response = request("session/set_model", codec.encodeSessionSetModel(nextId(), currentSession, modelId))
        val error = response.error
        if (error?.code == -32601) return false
        if (error != null) throw IllegalStateException(redactedError(error))
        mutableEvents.emit(AcpEvent.ModelChanged(modelId))
        return true
    }

    fun closeManually() {
        manuallyClosed = true
        readerJob?.cancel()
        pending.values.forEach { it.cancel() }
        pending.clear()
        permissionIds.clear()
        runCatching { transport.close() }
        mutableState.value = AcpConnectionState.DISCONNECTED
        mutableEvents.tryEmit(AcpEvent.ConnectionStateChanged(AcpConnectionState.DISCONNECTED))
    }

    override fun close() = closeManually()

    private suspend fun request(method: String, frame: String): AcpInboundFrame.Response {
        val id = frame.extractRequestId()
        val deferred = CompletableDeferred<AcpInboundFrame.Response>()
        pending[id] = deferred
        try {
            sendTracked(frame)
            return withTimeout(responseTimeoutMillis) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun readIncoming() {
        try {
            transport.incomingLines.collect { line ->
                recordFrame("received", line)
                when (val frame = codec.decodeLine(line)) {
                    is AcpInboundFrame.IgnoredNonJsonLine -> Unit
                    is AcpInboundFrame.Response -> pending.remove(codec.idKey(frame.id))?.complete(frame)
                    is AcpInboundFrame.Notification -> codec.parseNotificationEvents(frame, sessionId).forEach { event ->
                        when (event) {
                            is AcpEvent.TextChunk -> { promptHadText = true; lastTurnActivityAt = clockMillis() }
                            is AcpEvent.ThoughtChunk, is AcpEvent.ToolCallUpdated -> lastTurnActivityAt = clockMillis()
                            else -> Unit
                        }
                        mutableEvents.emit(event)
                    }
                    is AcpInboundFrame.Request -> {
                        if (codec.parsePermissionRequest(frame) != null) lastTurnActivityAt = clockMillis()
                        handleAgentRequest(frame)
                    }
                }
            }
            if (!manuallyClosed) fail("Connection lost", "Agent process closed its output")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!manuallyClosed) fail("Connection lost", failure.message)
        }
    }

    private suspend fun cancelOutstandingPermissions() {
        val outstanding = permissionIds.entries.toList()
        outstanding.forEach { (requestId, wireId) ->
            if (permissionIds.remove(requestId, wireId)) {
                runCatching { sendTracked(codec.encodePermissionResponse(wireId, null)) }
            }
        }
    }

    private suspend fun handleAgentRequest(request: AcpInboundFrame.Request) {
        val permission = codec.parsePermissionRequest(request)
        if (permission != null) {
            permissionIds[permission.requestId] = request.id
            mutableEvents.emit(permission)
            return
        }
        val reply = runCatching { requestHandler.handle(request) }.getOrNull()
        val encoded = when (reply) {
            is AcpClientReply.Success -> codec.encodeResponse(request.id, reply.result)
            is AcpClientReply.Failure -> codec.encodeErrorResponse(request.id, reply.code, reply.message)
            null -> codec.encodeErrorResponse(request.id, -32601, "Method not found")
        }
        sendTracked(encoded)
    }

    private suspend fun requestResult(method: String, frame: String): kotlinx.serialization.json.JsonElement {
        val response = try {
            request(method, frame)
        } catch (timeout: TimeoutCancellationException) {
            handshakeDiagnostics += diagnostic(method, codec.redactedRequestShape(frame), "Timed out")
            throw timeout
        }
        response.error?.let { error ->
            val errorDetail = buildString {
                append("{ code: ${error.code}, message: \"${codec.redactText(error.message)}\"")
                error.data?.let { append(", data: ${codec.redactedJson(it)}") }
                append(" }")
            }
            val detail = diagnostic(method, codec.redactedRequestShape(frame), errorDetail)
            handshakeDiagnostics += detail
            throw IllegalStateException(detail)
        }
        return response.result ?: JsonNull
    }

    private fun requireResult(response: AcpInboundFrame.Response): kotlinx.serialization.json.JsonElement {
        response.error?.let { throw IllegalStateException(redactedError(it)) }
        return response.result ?: JsonNull
    }

    fun diagnosticDetails(summary: String = "ACP diagnostic trace", maxFrames: Int = MAX_TRACE_FRAMES): String = synchronized(frameTrace) {
        buildString {
            append(transport.redact(codec.redactText(summary)))
            append("\nRecent ACP frames:")
            if (frameTrace.isEmpty()) append(" (none)") else frameTrace.toList().takeLast(maxFrames.coerceIn(0, MAX_TRACE_FRAMES)).forEach { append("\n").append(it) }
            append("\nstderr:")
            val stderr = transport.stderrTail(TRACE_STDERR_LINES).map { transport.redact(codec.redactText(it)) }
            if (stderr.isEmpty()) append(" (empty)") else stderr.forEach { append("\n").append(it.take(MAX_TRACE_CHARS)) }
        }.take(MAX_DIAGNOSTIC_LENGTH)
    }

    private suspend fun sendTracked(line: String) {
        recordFrame("sent", line)
        transport.sendLine(line)
    }

    private fun recordFrame(direction: String, line: String) = synchronized(frameTrace) {
        if (frameTrace.size == MAX_TRACE_FRAMES) frameTrace.removeFirst()
        val summary = transport.redact(codec.redactedFrameSummary(line, MAX_TRACE_CHARS))
        frameTrace.addLast("$direction: $summary")
    }

    private fun redactedError(error: AcpRpcError): String = buildString {
        append("${error.code}: ${codec.redactText(error.message)}")
        error.data?.let { append("; data: ").append(codec.redactedJson(it)) }
    }.take(MAX_DIAGNOSTIC_LENGTH)

    private fun diagnostic(method: String, params: String, error: String): String = buildString {
        append("method: ").append(method).append('\n')
        append("outgoing: ").append(params).append('\n')
        append("error: ").append(error).append('\n')
        val stderr = transport.stderrTail(8)
        append("stderr:")
        if (stderr.isEmpty()) append(" (empty)") else stderr.forEach { append("\n").append(transport.redact(codec.redactText(it)).take(MAX_TRACE_CHARS)) }
    }.take(MAX_DIAGNOSTIC_LENGTH)

    private fun diagnosticText(fallback: String): String =
        transport.redact(handshakeDiagnostics.takeIf { it.isNotEmpty() }?.joinToString("\n--- retry ---\n") ?: codec.redactText(fallback))
            .take(MAX_DIAGNOSTIC_LENGTH)

    private suspend fun fail(userMessage: String, technicalDetail: String?) {
        updateState(AcpConnectionState.ERROR(userMessage))
        val safeDetail = technicalDetail?.let { transport.redact(codec.redactText(it)).take(MAX_DIAGNOSTIC_LENGTH) }
        mutableEvents.emit(AcpEvent.ErrorOccurred(userMessage, safeDetail))
    }

    private suspend fun updateState(state: AcpConnectionState) {
        mutableState.value = state
        mutableEvents.emit(AcpEvent.ConnectionStateChanged(state))
    }

    private fun nextId() = requestIds.getAndIncrement()

    private fun String.extractRequestId(): String {
        val frame = codec.decodeLine(this) as? AcpInboundFrame.Request ?: return ""
        return codec.idKey(frame.id)
    }
}

private const val MAX_DIAGNOSTIC_LENGTH = 3_500
private const val WATCHDOG_IDLE_MILLIS = 20_000L
private const val WATCHDOG_CHECK_MILLIS = 1_000L
private const val MAX_TRACE_FRAMES = 20
private const val TRACE_STDERR_LINES = 12
private const val MAX_TRACE_CHARS = 320

private fun kotlinx.serialization.json.JsonElement.jsonObjectOrNull() = this as? kotlinx.serialization.json.JsonObject
private fun kotlinx.serialization.json.JsonObject.string(key: String) = this[key]?.let { (it as? JsonPrimitive)?.content }
private fun kotlinx.serialization.json.JsonObject.int(key: String) = this[key]?.let { (it as? JsonPrimitive)?.intOrNull }
