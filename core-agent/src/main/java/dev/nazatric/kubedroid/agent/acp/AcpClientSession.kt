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
    private var readerJob: Job? = null
    @Volatile private var sessionId: String? = null
    @Volatile private var availableModelIds: Set<String> = emptySet()
    @Volatile private var manuallyClosed = false

    suspend fun connect(cwd: String, mcpServers: List<McpServerConfig> = emptyList()): AcpSessionDescription {
        manuallyClosed = false
        updateState(AcpConnectionState.CONNECTING)
        readerJob = scope.launch { readIncoming() }
        try {
            val initialized = requireResult(request("initialize", codec.encodeInitialize(nextId()))).jsonObjectOrNull()
            val info = initialized?.get("serverInfo") ?: initialized?.get("agentInfo")
            mutableEvents.emit(
                AcpEvent.Initialized(
                    agentName = info?.jsonObjectOrNull()?.string("name"),
                    agentVersion = info?.jsonObjectOrNull()?.string("version"),
                    protocolVersion = initialized?.int("protocolVersion") ?: 1,
                ),
            )
            val created = requireResult(request("session/new", codec.encodeSessionNew(nextId(), cwd, mcpServers)))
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
            fail("The agent took too long to respond", "ACP handshake timed out")
            throw IllegalStateException("ACP handshake timed out", timeout)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            fail("Could not connect to this agent", failure.message)
            throw failure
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
        if (error != null) throw IllegalStateException("${error.code}: ${error.message}")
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

    private fun requireResult(response: AcpInboundFrame.Response): kotlinx.serialization.json.JsonElement {
        response.error?.let { throw IllegalStateException("${it.code}: ${it.message}") }
        return response.result ?: JsonNull
    }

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

private fun kotlinx.serialization.json.JsonElement.jsonObjectOrNull() = this as? kotlinx.serialization.json.JsonObject
private fun kotlinx.serialization.json.JsonObject.string(key: String) = this[key]?.let { (it as? JsonPrimitive)?.content }
private fun kotlinx.serialization.json.JsonObject.int(key: String) = this[key]?.let { (it as? JsonPrimitive)?.intOrNull }
