package dev.nazatric.kubedroid.agent.acp

import dev.nazatric.kubedroid.core.agent.AgentId
import kotlinx.coroutines.CancellationException
import dev.nazatric.kubedroid.agent.mcp.McpServerConfig
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AcpBridgeSupervisor(
    private val scope: CoroutineScope,
    private val transportFactory: AcpTransportFactory,
    private val requestHandler: AcpClientRequestHandler = AcpClientRequestHandler { null },
    private val codec: AcpJsonRpcCodec = AcpJsonRpcCodec(),
    private val backoff: List<Long> = listOf(1_000, 2_000, 4_000),
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val responseTimeoutMillis: Long = 120_000,
    private val mcpServers: () -> List<McpServerConfig> = { emptyList() },
    private val handshakeRecovery: suspend (AcpAgentCapability, String) -> Boolean = { _, _ -> false },
) : AutoCloseable {
    private val mutableState = MutableStateFlow<AcpConnectionState>(AcpConnectionState.DISCONNECTED)
    val state = mutableState.asStateFlow()
    private val mutableEvents = MutableSharedFlow<AcpEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<AcpEvent> = mutableEvents.asSharedFlow()
    @Volatile private var activeAgent: AcpAgentCapability? = null
    @Volatile private var activeCwd: String? = null
    @Volatile private var activeProtocolCwd: String? = null
    @Volatile private var current: AcpClientSession? = null
    @Volatile private var manuallyDisconnected = true
    private var reconnectJob: Job? = null
    private var eventJob: Job? = null
    @Volatile private var generation = 0L
    @Volatile private var connectedGeneration = -1L

    suspend fun connect(agent: AcpAgentCapability, cwd: String, protocolCwd: String = cwd) {
        require(agent.supportsAcp) { "This agent uses Terminal mode" }
        generation++
        val selectedGeneration = generation
        reconnectJob?.cancel()
        current?.closeManually()
        activeAgent = agent
        activeCwd = cwd
        activeProtocolCwd = protocolCwd
        manuallyDisconnected = false
        mutableState.value = AcpConnectionState.CONNECTING
        publishState(AcpConnectionState.CONNECTING)
        establishWithRecovery(agent, cwd, protocolCwd, selectedGeneration)
    }

    suspend fun reconnect() {
        val agent = activeAgent ?: return
        val cwd = activeCwd ?: return
        val protocolCwd = activeProtocolCwd ?: cwd
        generation++
        val selectedGeneration = generation
        reconnectJob?.cancel()
        current?.closeManually()
        manuallyDisconnected = false
        publishState(AcpConnectionState.CONNECTING)
        establishWithRecovery(agent, cwd, protocolCwd, selectedGeneration)
    }

    suspend fun sendPrompt(text: String) = requireNotNull(current) { "Agent is not connected" }.sendPrompt(text)
    suspend fun setModel(modelId: String): Boolean = current?.setModel(modelId) ?: false
    suspend fun respondToPermission(requestId: String, optionId: String?) = current?.respondToPermission(requestId, optionId) ?: Unit
    suspend fun cancelCurrentTurn() = current?.cancelCurrentTurn() ?: Unit

    suspend fun forceRestart() = reconnect()

    fun disconnect() {
        generation++
        manuallyDisconnected = true
        reconnectJob?.cancel()
        eventJob?.cancel()
        current?.closeManually()
        current = null
        mutableState.value = AcpConnectionState.DISCONNECTED
        mutableEvents.tryEmit(AcpEvent.ConnectionStateChanged(AcpConnectionState.DISCONNECTED))
    }

    override fun close() = disconnect()

    private suspend fun establishWithRecovery(
        agent: AcpAgentCapability,
        cwd: String,
        protocolCwd: String,
        selectedGeneration: Long,
    ) {
        try {
            establish(agent, cwd, protocolCwd, selectedGeneration)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val repaired = try {
                handshakeRecovery(agent, cwd)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (selectedGeneration != generation || manuallyDisconnected) return
            if (!repaired) {
                setError("Could not connect to this agent", failure.message)
                return
            }
            current?.closeManually()
            current = null
            publishState(AcpConnectionState.CONNECTING)
            try {
                establish(agent, cwd, protocolCwd, selectedGeneration)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (retryFailure: Exception) {
                if (selectedGeneration == generation && !manuallyDisconnected) {
                    setError("Could not connect to this agent", retryFailure.message ?: failure.message)
                }
            }
        }
    }

    private suspend fun establish(agent: AcpAgentCapability, cwd: String, protocolCwd: String, selectedGeneration: Long) {
        if (selectedGeneration != generation || manuallyDisconnected) return
        val transport = transportFactory.create(agent, cwd)
        if (selectedGeneration != generation || manuallyDisconnected) {
            transport.close()
            return
        }
        val session = AcpClientSession(transport, scope, requestHandler, codec, responseTimeoutMillis)
        current = session
        eventJob?.cancel()
        eventJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            session.events.collect { event ->
                mutableEvents.emit(event)
                if (event is AcpEvent.ConnectionStateChanged && selectedGeneration == generation) {
                    // Reconnect closes the previous session deliberately. Do not let its
                    // DISCONNECTED event overwrite RECONNECTING or the terminal retry error.
                    if (event.state != AcpConnectionState.DISCONNECTED || manuallyDisconnected) {
                        mutableState.value = event.state
                    }
                    if (event.state is AcpConnectionState.ERROR && !manuallyDisconnected && selectedGeneration == connectedGeneration) {
                        scheduleReconnect(selectedGeneration)
                    }
                }
            }
        }
        var connected = false
        try {
            session.connect(protocolCwd, mcpServers())
            if (selectedGeneration == generation && !manuallyDisconnected) {
                connected = true
                connectedGeneration = selectedGeneration
            }
        } finally {
            if (!connected) {
                session.closeManually()
                if (current === session) current = null
            }
        }
    }

    private fun scheduleReconnect(selectedGeneration: Long) {
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            for (waitMillis in backoff) {
                if (selectedGeneration != generation || manuallyDisconnected) return@launch
                publishState(AcpConnectionState.RECONNECTING)
                pause(waitMillis)
                if (selectedGeneration != generation || manuallyDisconnected) return@launch
                val agent = activeAgent ?: return@launch
                val cwd = activeCwd ?: return@launch
                val protocolCwd = activeProtocolCwd ?: cwd
                current?.closeManually()
                try {
                    establish(agent, cwd, protocolCwd, selectedGeneration)
                    if (mutableState.value !is AcpConnectionState.ERROR) return@launch
                } catch (_: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                } catch (_: CancellationException) {
                    return@launch
                } catch (_: Exception) {
                    Unit
                }
            }
            if (selectedGeneration == generation && !manuallyDisconnected) setError("Connection lost", null)
        }
    }

    private suspend fun setError(userMessage: String, technical: String?) {
        publishState(AcpConnectionState.ERROR(userMessage))
        mutableEvents.emit(AcpEvent.ErrorOccurred(userMessage, technical))
    }

    private suspend fun publishState(next: AcpConnectionState) {
        mutableState.value = next
        mutableEvents.emit(AcpEvent.ConnectionStateChanged(next))
    }
}
