package dev.nazatric.kubedroid.agent.acp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class AcpClientSession(
    private val transport: AcpTransport,
    private val scope: CoroutineScope,
    private val requestHandler: AcpClientRequestHandler = AcpClientRequestHandler { null },
    private val codec: AcpJsonRpcCodec = AcpJsonRpcCodec(),
    private val responseTimeoutMillis: Long = 45_000,
) : AutoCloseable {
    private val mutableState = MutableStateFlow<AcpConnectionState>(AcpConnectionState.DISCONNECTED)
    val state = mutableState.asStateFlow()
    private val mutableEvents = MutableSharedFlow<AcpEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<AcpEvent> = mutableEvents.asSharedFlow()
    private val requestIds = AtomicLong(1)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<AcpInboundFrame.Response>>()
    private val permissionIds = ConcurrentHashMap<String, kotlinx.serialization.json.JsonElement>()
    private val handshakeDiagnostics = mutableListOf<String>()
    private var readerJob: Job? = null
    @Volatile private var sessionId: String? = null
    @Volatile private var availableModelIds: Set<String> = emptySet()
    @Volatile private var manuallyClosed = false

    suspend fun connect(cwd: String, mcpServers: List<McpServerConfig> = emptyList()): AcpSessionDescription {
        manuallyClosed = false
        updateState(AcpConnectionState.CONNECTING)
        handshakeDiagnostics.clear()
        readerJob = scope.launch { readIncoming() }
        try {
            val initialized = requestResult("initialize", codec.encodeInitialize(nextId())).jsonObjectOrNull()
            val info = initialized?.get("serverInfo") ?: initialized?.get("agentInfo")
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
        updateState(AcpConnectionState.BUSY)
        try {
            val result = requireResult(request("session/prompt", codec.encodeSessionPrompt(nextId(), currentSession, text)))
            mutableEvents.emit(AcpEvent.TurnCompleted(currentSession, result.jsonObjectOrNull()?.string("stopReason") ?: "completed"))
            updateState(AcpConnectionState.READY)
        } catch (timeout: TimeoutCancellationException) {
            fail("The agent stopped responding", "ACP prompt timed out")
            throw IllegalStateException("ACP prompt timed out", timeout)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            fail("The agent could not finish that message", failure.message)
            throw failure
        }
    }

    suspend fun respondToPermission(requestId: String, optionId: String?) {
        val wireId = permissionIds.remove(requestId) ?: return
        transport.sendLine(codec.encodePermissionResponse(wireId, optionId))
    }

    suspend fun cancelCurrentTurn() {
        val currentSession = sessionId ?: return
        transport.sendLine(codec.encodeSessionCancel(currentSession))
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
            transport.sendLine(frame)
            return withTimeout(responseTimeoutMillis) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun readIncoming() {
        try {
            transport.incomingLines.collect { line ->
                when (val frame = codec.decodeLine(line)) {
                    is AcpInboundFrame.IgnoredNonJsonLine -> Unit
                    is AcpInboundFrame.Response -> pending.remove(codec.idKey(frame.id))?.complete(frame)
                    is AcpInboundFrame.Notification -> codec.parseNotificationEvents(frame, sessionId).forEach { mutableEvents.emit(it) }
                    is AcpInboundFrame.Request -> handleAgentRequest(frame)
                }
            }
            if (!manuallyClosed) fail("Connection lost", "Agent process closed its output")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!manuallyClosed) fail("Connection lost", failure.message)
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
        transport.sendLine(encoded)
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
        if (stderr.isEmpty()) append(" (empty)") else stderr.forEach { append("\n").append(codec.redactText(it)) }
    }.take(MAX_DIAGNOSTIC_LENGTH)

    private fun diagnosticText(fallback: String): String =
        (handshakeDiagnostics.takeIf { it.isNotEmpty() }?.joinToString("\n--- retry ---\n") ?: codec.redactText(fallback))
            .take(MAX_DIAGNOSTIC_LENGTH)

    private suspend fun fail(userMessage: String, technicalDetail: String?) {
        updateState(AcpConnectionState.ERROR(userMessage))
        mutableEvents.emit(AcpEvent.ErrorOccurred(userMessage, technicalDetail))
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

private fun kotlinx.serialization.json.JsonElement.jsonObjectOrNull() = this as? kotlinx.serialization.json.JsonObject
private fun kotlinx.serialization.json.JsonObject.string(key: String) = this[key]?.let { (it as? JsonPrimitive)?.content }
private fun kotlinx.serialization.json.JsonObject.int(key: String) = this[key]?.let { (it as? JsonPrimitive)?.intOrNull }
