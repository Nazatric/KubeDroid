package dev.nazatric.kubedroid.agent.acp

import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AcpClientSessionAndReconnectTest {
    private class FakeTransport(
        private val answerHandshake: Boolean = true,
        private val modelSwitchSupported: Boolean = true,
        private val emitPromptText: Boolean = true,
        private val failPrompt: Boolean = false,
        private val promptStopReason: String = "end_turn",
        private val permissionDuringPrompt: Boolean = false,
    ) : AcpTransport {
        private val incoming = Channel<String>(Channel.UNLIMITED)
        override val incomingLines = incoming.receiveAsFlow()
        val sent = mutableListOf<String>()
        private val json = Json

        override suspend fun sendLine(line: String) {
            sent += line
            val frame = json.parseToJsonElement(line).jsonObject
            val method = frame["method"]?.jsonPrimitive?.content ?: return
            val id = frame["id"]?.toString() ?: return
            if (!answerHandshake) return
            when (method) {
                "initialize" -> incoming.send("""{"jsonrpc":"2.0","id":$id,"result":{"protocolVersion":1,"serverInfo":{"name":"Test Agent","version":"1"}}}""")
                "session/new" -> incoming.send("""{"jsonrpc":"2.0","id":$id,"result":{"sessionId":"session-1","availableModels":[{"modelId":"model-1","name":"Model One"}]}}""")
                "session/set_model" -> if (modelSwitchSupported) incoming.send("""{"jsonrpc":"2.0","id":$id,"result":{}}""")
                    else incoming.send("""{"jsonrpc":"2.0","id":$id,"error":{"code":-32601,"message":"Method not found"}}""")
                "session/prompt" -> {
                    if (permissionDuringPrompt) {
                        incoming.send("""{"jsonrpc":"2.0","id":"pending-permission","method":"session/request_permission","params":{"sessionId":"session-1","options":[{"optionId":"allow","name":"Allow"}]}}""")
                    }
                    if (failPrompt) {
                        incoming.send("""{"jsonrpc":"2.0","id":$id,"error":{"code":-32000,"message":"provider failed"}}""")
                        return
                    }
                    if (emitPromptText) {
                        incoming.send("""{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"session-1","update":{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"hello"}}}}""")
                        incoming.send("""{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"session-1","update":{"sessionUpdate":"tool_call","toolCallId":"tool-1","title":"Read files","status":"in_progress"}}}""")
                    }
                    incoming.send("""{"jsonrpc":"2.0","id":$id,"result":{"stopReason":"$promptStopReason"}}""")
                }
            }
        }

        suspend fun sendAgentLine(line: String) = incoming.send(line)
        fun drop() { incoming.close(IllegalStateException("Fake agent process exited")) }
        override fun close() { incoming.close() }
    }

    @Test fun handshakesStreamsChunksAndCancelsTurns() = runTest {
        val transport = FakeTransport()
        val session = AcpClientSession(transport, backgroundScope)
        val events = Channel<AcpEvent>(Channel.UNLIMITED)
        backgroundScope.launch { session.events.collect { events.send(it) } }

        val description = session.connect("/workspace")
        assertEquals("session-1", description.sessionId)
        assertTrue(session.state.value is AcpConnectionState.READY)
        session.sendPrompt("Hello")
        advanceUntilIdle()
        val received = mutableListOf<AcpEvent>()
        withTimeout(1_000) {
            while (received.none { it is AcpEvent.TurnCompleted }) received += events.receive()
        }
        assertTrue(received.any { it is AcpEvent.TextChunk && it.text == "hello" })
        assertTrue(received.any { it is AcpEvent.ToolCallUpdated && it.toolCall.title == "Read files" })
        assertTrue(received.any { it is AcpEvent.TurnCompleted })
        session.cancelCurrentTurn()
        assertTrue(transport.sent.any { it.contains("session/cancel") })
        session.closeManually()
    }

    @Test fun promptWithNoAssistantTextEmitsVisibleEmptyTurnAndFailureIsSurfaced() = runTest {
        val emptySession = AcpClientSession(FakeTransport(emitPromptText = false), backgroundScope)
        val emptyEvents = Channel<AcpEvent>(Channel.UNLIMITED)
        backgroundScope.launch { emptySession.events.collect { emptyEvents.send(it) } }
        emptySession.connect("/workspace")
        emptySession.sendPrompt("Say nothing")
        val received = mutableListOf<AcpEvent>()
        withTimeout(1_000) { while (received.none { it is AcpEvent.TurnCompleted }) received += emptyEvents.receive() }
        assertTrue(received.any { it is AcpEvent.EmptyTurn })
        emptySession.closeManually()

        val failedSession = AcpClientSession(FakeTransport(failPrompt = true), backgroundScope)
        val failures = Channel<AcpEvent.TurnFailed>(Channel.UNLIMITED)
        backgroundScope.launch { failedSession.events.collect { if (it is AcpEvent.TurnFailed) failures.send(it) } }
        failedSession.connect("/workspace")
        runCatching { failedSession.sendPrompt("Cause an error") }
        assertTrue(failures.receive().details.contains("provider failed"))
        failedSession.closeManually()

        val stopReasonSession = AcpClientSession(FakeTransport(emitPromptText = false, promptStopReason = "error"), backgroundScope)
        val stopReasonFailures = Channel<AcpEvent.TurnFailed>(Channel.UNLIMITED)
        backgroundScope.launch { stopReasonSession.events.collect { if (it is AcpEvent.TurnFailed) stopReasonFailures.send(it) } }
        stopReasonSession.connect("/workspace")
        stopReasonSession.sendPrompt("Trigger a provider error")
        assertTrue(stopReasonFailures.receive().details.contains("stop reason: error"))
        stopReasonSession.closeManually()
    }

    @Test fun permissionRequestsRoundTripWithOriginalJsonRpcId() = runTest {
        val transport = FakeTransport()
        val session = AcpClientSession(transport, backgroundScope)
        val events = Channel<AcpEvent.PermissionRequested>(Channel.UNLIMITED)
        backgroundScope.launch { session.events.collect { if (it is AcpEvent.PermissionRequested) events.send(it) } }
        session.connect("/workspace")
        transport.sendAgentLine("""{"jsonrpc":"2.0","id":"request-7","method":"session/request_permission","params":{"sessionId":"session-1","toolCall":{"title":"Write a file"},"options":[{"optionId":"allow-once","name":"Allow once"}]}}""")
        val request = events.receive()
        assertEquals("request-7", request.requestId)
        assertEquals("Write a file", request.title)
        session.respondToPermission(request.requestId, "allow-once")
        val response = transport.sent.last()
        assertTrue(response.contains("\"id\":\"request-7\""))
        assertTrue(response.contains("allow-once"))
        session.closeManually()
    }

    @Test fun completedPromptCancelsUnansweredPermissionRequest() = runTest {
        val transport = FakeTransport(permissionDuringPrompt = true)
        val session = AcpClientSession(transport, backgroundScope)
        val requests = Channel<AcpEvent.PermissionRequested>(Channel.UNLIMITED)
        backgroundScope.launch { session.events.collect { if (it is AcpEvent.PermissionRequested) requests.send(it) } }
        session.connect("/workspace")
        session.sendPrompt("Finish with an unanswered permission")
        assertEquals("pending-permission", requests.receive().requestId)
        assertTrue(transport.sent.any { it.contains("pending-permission") && it.contains("cancelled") })
        session.closeManually()
    }

    @Test fun modelSwitchOnlyUsesAdvertisedModelsAndGracefullyHandlesUnsupportedAgents() = runTest {
        val supportedTransport = FakeTransport()
        val supported = AcpClientSession(supportedTransport, backgroundScope)
        val description = supported.connect("/workspace")
        assertEquals(listOf(AcpModelInfo("model-1", "Model One")), description.availableModels)
        assertTrue(supported.setModel("model-1"))
        assertTrue(supported.state.value == AcpConnectionState.READY)
        assertTrue(supportedTransport.sent.any { it.contains("session/set_model") && it.contains("model-1") })
        assertTrue(!supported.setModel("unknown-model"))
        supported.closeManually()

        val olderAgent = AcpClientSession(FakeTransport(modelSwitchSupported = false), backgroundScope)
        olderAgent.connect("/workspace")
        assertTrue(!olderAgent.setModel("model-1"))
        olderAgent.closeManually()
    }

    @Test fun unexpectedExitRetriesWithCappedBackoffThenShowsReconnectError() = runTest {
        val transports = mutableListOf<FakeTransport>()
        val waits = mutableListOf<Long>()
        var attempts = 0
        val supervisor = AcpBridgeSupervisor(
            scope = backgroundScope,
            transportFactory = AcpTransportFactory { _, _ ->
                attempts++
                if (attempts == 1) FakeTransport().also(transports::add)
                else error("Agent process could not be started")
            },
            backoff = listOf(1_000, 2_000, 4_000),
            pause = { waits += it },
            responseTimeoutMillis = 10,
        )
        supervisor.connect(AcpAgentSpec.OPENCODE, "/workspace")
        transports.first().drop()
        runCurrent()
        advanceUntilIdle()
        assertEquals(listOf(1_000L, 2_000L, 4_000L), waits)
        assertEquals(4, attempts)
        assertEquals(1, transports.size)
        assertEquals(AcpConnectionState.ERROR("Connection lost"), supervisor.state.value)
        supervisor.close()
    }
}
