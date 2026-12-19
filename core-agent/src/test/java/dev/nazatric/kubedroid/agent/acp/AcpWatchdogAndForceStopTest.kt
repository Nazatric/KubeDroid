package dev.nazatric.kubedroid.agent.acp

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AcpWatchdogAndForceStopTest {
    private class HangingTransport(private val stderr: List<String> = emptyList()) : AcpTransport {
        private val incoming = Channel<String>(Channel.UNLIMITED)
        override val incomingLines = incoming.receiveAsFlow()
        val sent = mutableListOf<String>()
        var closed = false
        override fun stderrTail(maxLines: Int): List<String> = stderr.takeLast(maxLines)
        override suspend fun sendLine(line: String) {
            sent += line
            val frame = Json.parseToJsonElement(line).jsonObject
            val method = frame["method"]?.jsonPrimitive?.content ?: return
            val id = frame["id"]?.toString() ?: return
            when (method) {
                "initialize" -> incoming.send("""{"jsonrpc":"2.0","id":$id,"result":{"protocolVersion":1,"serverInfo":{"name":"OpenCode","version":"1"}}}""")
                "session/new" -> incoming.send("""{"jsonrpc":"2.0","id":$id,"result":{"sessionId":"s1"}}""")
            }
        }
        override fun close() { closed = true; incoming.close() }
    }

    @Test fun idleBusyPromptEmitsRateLimitHintAndRedactedTrace() = runTest {
        val transport = HangingTransport(listOf("HTTP 429 rate limit; token=private-value"))
        val session = AcpClientSession(
            transport = transport,
            scope = backgroundScope,
            responseTimeoutMillis = 60_000,
            clockMillis = { testScheduler.currentTime },
        )
        val events = Channel<AcpEvent>(Channel.UNLIMITED)
        backgroundScope.launch { session.events.collect(events::send) }
        session.connect("/workspace")
        val prompt = backgroundScope.launch { runCatching { session.sendPrompt("wait") } }
        runCurrent()
        advanceTimeBy(20_000)
        runCurrent()
        var found: AcpEvent.Watchdog? = null
        while (true) {
            val event = events.tryReceive().getOrNull() ?: break
            if (event is AcpEvent.Watchdog) found = event
        }
        assertTrue(found?.hint.orEmpty().contains("rate limiting"))
        assertTrue(found?.details.orEmpty().contains("Recent ACP frames:"))
        assertTrue(!found?.details.orEmpty().contains("private-value"))
        session.closeManually()
        prompt.cancel()
    }

    @Test fun forceRestartClosesHungProcessAndRestoresReadySession() = runTest {
        val transports = mutableListOf<HangingTransport>()
        val supervisor = AcpBridgeSupervisor(
            scope = backgroundScope,
            transportFactory = AcpTransportFactory { _, _ -> HangingTransport().also(transports::add) },
            responseTimeoutMillis = 60_000,
        )
        supervisor.connect(dev.nazatric.kubedroid.core.agent.AcpAgentSpec.OPENCODE, "/workspace")
        val prompt = backgroundScope.launch { runCatching { supervisor.sendPrompt("hang") } }
        runCurrent()
        assertEquals(AcpConnectionState.BUSY, supervisor.state.value)
        val restart = launch { supervisor.forceRestart() }
        runCurrent()
        restart.join()
        assertEquals(AcpConnectionState.READY, supervisor.state.value)
        assertTrue(transports.first().closed)
        assertEquals(2, transports.size)
        supervisor.close()
        prompt.cancel()
    }
}
