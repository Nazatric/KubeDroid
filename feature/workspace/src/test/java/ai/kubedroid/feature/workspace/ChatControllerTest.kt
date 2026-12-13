package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.AgentEngine
import ai.kubedroid.core.agentbridge.AgentEvent
import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.agentbridge.Health
import ai.kubedroid.core.agentbridge.ModelRef
import ai.kubedroid.core.agentbridge.ReasoningEffort
import ai.kubedroid.core.agentbridge.AgentMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatControllerTest {

    private class FakeEngine(
        private val events: List<AgentEvent>,
        /** Events for sends after the first — lets retry() succeed after a failure. */
        var nextTurn: List<AgentEvent> = events,
    ) : AgentEngine {
        var aborts = 0
        var lastText: String? = null
        var sent = 0

        override val id: EngineId = EngineId.OPENCODE

        override suspend fun boot(): Result<Unit> = Result.success(Unit)

        override suspend fun listModels(): List<ModelRef> = emptyList()

        override suspend fun newSession(projectDir: String): String = "session-1"

        override fun send(
            sessionId: String,
            text: String,
            model: ModelRef?,
            effort: ReasoningEffort?,
            mode: AgentMode,
            files: List<String>,
        ): Flow<AgentEvent> = flow {
            sent += 1
            lastText = text
            val turnEvents = if (sent == 1) events else nextTurn
            for (event in turnEvents) {
                // Keep the stream open long enough for abort() to hit a live turn.
                if (event is AgentEvent.Completed) kotlinx.coroutines.delay(10_000)
                emit(event)
            }
        }

        override suspend fun abort(sessionId: String) {
            aborts += 1
        }

        override suspend fun resume(sessionId: String): String = sessionId

        override suspend fun health(): Health = Health.Up("fake")

        override suspend fun shutdown() = Unit
    }

    private fun TestScope.controllerWith(events: List<AgentEvent>): Pair<ChatController, FakeEngine> {
        val controller = ChatController(this)
        val engine = FakeEngine(events)
        controller.attach(engine, "session-1")
        return controller to engine
    }

    @Test
    fun `send builds a user row and streams deltas into one assistant row`() = runTest {
        val (controller, engine) = controllerWith(
            listOf(
                AgentEvent.Started("session-1"),
                AgentEvent.TextDelta("Hel"),
                AgentEvent.TextDelta("lo"),
                AgentEvent.Completed("success"),
            ),
        )
        assertTrue(controller.send(OutgoingTurn("hi")))
        advanceUntilIdle()

        val state = controller.state.value
        assertEquals(2, state.items.size)
        val user = state.items[0] as UserMessage
        assertEquals("hi", user.text)
        val assistant = state.items[1] as AssistantMessage
        assertEquals("Hello", assistant.text)
        assertTrue(assistant.done)
        assertFalse(state.streaming)
        assertEquals("hi", engine.lastText)
    }

    @Test
    fun `failed turn renders a retryable error card and retry resends`() = runTest {
        val (controller, engine) = controllerWith(
            events = listOf(
                AgentEvent.Failed(code = "sse", detail = "dropped", retryable = true),
            ),
        )
        // Retry succeeds: second send completes cleanly so no error card remains.
        engine.nextTurn = listOf(
            AgentEvent.Started("session-1"),
            AgentEvent.Completed("ok"),
        )
        controller.send(OutgoingTurn("try again"))
        advanceUntilIdle()

        var state = controller.state.value
        val error = state.items.filterIsInstance<ErrorCard>().single()
        assertEquals("sse", error.code)
        assertTrue(error.retryable)
        assertEquals(1, engine.sent)

        assertTrue(controller.retry())
        advanceUntilIdle()
        state = controller.state.value
        assertEquals("try again", engine.lastText)
        assertEquals(2, engine.sent)
        assertTrue(state.items.none { it is ErrorCard })
    }

    @Test
    fun `abort stops the stream and marks the assistant row done`() = runTest {
        val (controller, _) = controllerWith(
            listOf(
                AgentEvent.TextDelta("partial"),
                AgentEvent.Completed("ok"),
            ),
        )
        controller.send(OutgoingTurn("x"))
        runCurrent()
        val midStream = controller.state.value
        assertTrue(midStream.streaming)
        assertEquals("partial", midStream.items.filterIsInstance<AssistantMessage>().single().text)

        controller.abort()
        advanceUntilIdle()

        val state = controller.state.value
        assertFalse(state.streaming)
        val assistant = state.items.filterIsInstance<AssistantMessage>().single()
        assertTrue(assistant.done)
    }

    @Test
    fun `tool and usage events update the assistant row`() = runTest {
        val (controller, _) = controllerWith(
            listOf(
                AgentEvent.ToolCall("t1", "bash", """{"command":"ls"}""", AgentEvent.ToolCall.Status.RUNNING),
                AgentEvent.ToolResult("t1", "file.txt", false),
                AgentEvent.Usage(10, 5, 0.01),
                AgentEvent.Completed("ok"),
            ),
        )
        controller.send(OutgoingTurn("run"))
        advanceUntilIdle()

        val assistant = controller.state.value.items.filterIsInstance<AssistantMessage>().single()
        assertEquals(1, assistant.tools.size)
        assertEquals("file.txt", assistant.tools[0].output)
        assertEquals(10, assistant.inputTokens)
        assertEquals(0.01, assistant.costUsd!!, 1e-9)
    }

    @Test
    fun `clear wipes the feed and cancels the turn`() = runTest {
        val (controller, engine) = controllerWith(
            listOf(AgentEvent.TextDelta("x")),
        )
        controller.send(OutgoingTurn("x"))
        runCurrent()
        controller.clear()
        advanceUntilIdle()

        assertTrue(controller.state.value.items.isEmpty())
        assertFalse(controller.state.value.streaming)
        assertTrue(engine.aborts >= 1)
    }

    @Test
    fun `empty draft cannot be sent`() = runTest {
        val (controller, _) = controllerWith(emptyList())
        assertFalse(controller.send(OutgoingTurn("   ")))
        assertFalse(controller.retry())
    }

    @Test
    fun `event application is pure state mutation for unknown session rows`() {
        val controller = ChatController(TestScope())
        // Events before any send must not crash or invent rows.
        controller.onEvent(AgentEvent.TextDelta("stray"))
        controller.onEvent(AgentEvent.Completed("idle"))
        assertTrue(controller.state.value.items.isEmpty())
    }


    // -------------------------------------------------- P2 isolation

    @Test
    fun `model handoff keeps the engine session and the whole feed`() = runTest {
        val (controller, engine) = controllerWith(
            listOf(
                AgentEvent.Started("session-1"),
                AgentEvent.TextDelta("first"),
                AgentEvent.Completed("success"),
            ),
        )
        assertTrue(controller.send(OutgoingTurn("hello")))
        advanceUntilIdle()
        val feedBefore = controller.state.value.items.size
        assertTrue(feedBefore > 0)

        // Seamless mid-chat model switch: the controller must NOT reset
        // the feed or detach — history/project memory/folder stay on the
        // SAME engine session (the engine swaps models via its own
        // endpoint, keeping every prior message).
        val next = ModelRef(
            provider = "google",
            id = "gemini-2.5-flash",
            displayName = "Gemini 2.5 Flash",
            isFree = true,
            contextWindow = 1_048_576,
            reasoning = true,
            engine = EngineId.OPENCODE,
        )
        controller.selectModel(next)
        advanceUntilIdle()

        val afterSwitch = controller.state.value
        assertEquals(next, afterSwitch.selectedModel)
        assertEquals("feed must survive the model switch", feedBefore, afterSwitch.items.size)

        // The same session keeps accepting turns after the switch.
        assertTrue(controller.send(OutgoingTurn("again")))
        advanceUntilIdle()
        assertEquals("turn after switch must append, not replace", 2, engine.sent)
        assertTrue(controller.state.value.items.size > feedBefore)
    }

    @Test
    fun `two concurrent chats keep completely separate feeds`() = runTest {
        val chatA = ChatController(this)
        val chatB = ChatController(this)
        val engineA = FakeEngine(
            listOf(
                AgentEvent.Started("session-A"),
                AgentEvent.TextDelta("AAA"),
                AgentEvent.Completed("success"),
            ),
        )
        val engineB = FakeEngine(
            listOf(
                AgentEvent.Started("session-B"),
                AgentEvent.TextDelta("BBB"),
                AgentEvent.Completed("success"),
            ),
        )
        chatA.attach(engineA, "session-A")
        chatB.attach(engineB, "session-B")

        assertTrue(chatA.send(OutgoingTurn("from A")))
        advanceUntilIdle()
        assertTrue(chatB.send(OutgoingTurn("from B")))
        advanceUntilIdle()

        val feedA = chatA.state.value.items.toString()
        val feedB = chatB.state.value.items.toString()
        assertTrue("chat A must contain its own reply: $feedA", feedA.contains("AAA"))
        assertFalse("chat A must not see B's reply: $feedA", feedA.contains("BBB"))
        assertTrue("chat B must contain its own reply: $feedB", feedB.contains("BBB"))
        assertFalse("chat B must not see A's reply: $feedB", feedB.contains("AAA"))

        // Clearing one chat must never touch the other.
        chatA.clear()
        advanceUntilIdle()
        assertTrue(chatA.state.value.items.isEmpty())
        assertFalse(chatB.state.value.items.isEmpty())
    }
}
