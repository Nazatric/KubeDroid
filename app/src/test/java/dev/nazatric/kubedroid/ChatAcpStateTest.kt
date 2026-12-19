package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.acp.AcpPermissionOption
import dev.nazatric.kubedroid.agent.acp.AcpModelInfo
import dev.nazatric.kubedroid.agent.acp.AcpModeInfo
import dev.nazatric.kubedroid.agent.acp.AcpConfigOption
import dev.nazatric.kubedroid.agent.acp.AcpSlashCommand
import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAcpStateTest {
    @Test fun chatAccessRequiresBothInstalledAgentAndReadyLinux() {
        assertFalse(canUseAcpChat(false, AgentInstallStatus.INSTALLED))
        assertFalse(canUseAcpChat(true, AgentInstallStatus.CHECKING))
        assertFalse(canUseAcpChat(true, AgentInstallStatus.NOT_INSTALLED))
        assertTrue(canUseAcpChat(true, AgentInstallStatus.INSTALLED))
    }

    @Test fun modelAndSlashCommandUpdatesReachTheChatSwitcherAndPicker() {
        val initial = ChatAgentState()
        val ready = ChatAcpStateReducer.apply(
            initial,
            AcpEvent.SessionReady("s1", availableModels = listOf(AcpModelInfo("m1", "Model One")), availableModes = listOf(AcpModeInfo("ask", "Ask")), currentModelId = "m1", currentModeId = "ask"),
            1L,
        ).state
        assertEquals("m1", ready.currentModelId)
        assertEquals("Model One", ready.availableModels.single().name)
        assertEquals("ask", ready.currentModeId)
        assertEquals("Ask", ready.availableModes.single().name)
        val withConfig = ChatAcpStateReducer.apply(ready, AcpEvent.ConfigOptionsUpdated("s1", listOf(AcpConfigOption("temperature", currentValue = JsonPrimitive(0.2)))), 1L).state
        assertEquals("temperature", withConfig.configOptions.single().id)
        val switched = ChatAcpStateReducer.apply(ready, AcpEvent.ModelChanged("m2"), 1L).state
        assertEquals("m2", switched.currentModelId)
        val commands = ChatAcpStateReducer.apply(
            switched,
            AcpEvent.CommandsUpdated("s1", listOf(AcpSlashCommand("review", "Review changes"))),
            1L,
        ).state
        assertEquals("review", commands.commands.single().name)
        assertEquals("Review changes", commands.commands.single().description)
    }

    @Test fun newAssistantTurnDoesNotOverwriteEarlierAssistantReply() {
        val history = ChatAgentState(messages = listOf(
            ChatLine(1L, "First answer", assistant = true),
            ChatLine(2L, "Next question", assistant = false),
        ))
        val updated = ChatAcpStateReducer.apply(history, AcpEvent.TextChunk("s1", "Second answer"), 3L).state
        assertEquals(3, updated.messages.size)
        assertEquals("First answer", updated.messages[0].text)
        assertEquals("Next question", updated.messages[1].text)
        assertEquals("Second answer", updated.messages[2].text)
    }

    @Test fun agentSwitchHandoffIncludesRecentConversationInOrderWithoutHiddenThoughts() {
        val context = ChatConversationHandoff.build(listOf(
            ChatLine(1L, "First question", assistant = false),
            ChatLine(2L, "First answer", assistant = true, thoughtText = "private reasoning"),
            ChatLine(3L, "Follow-up", assistant = false),
        ))!!
        assertTrue(context.indexOf("First question") < context.indexOf("First answer"))
        assertTrue(context.indexOf("First answer") < context.indexOf("Follow-up"))
        assertFalse(context.contains("private reasoning"))
        assertTrue(ChatConversationHandoff.build(emptyList()) == null)
    }

    @Test fun emptyTurnAndTurnFailureAreVisibleInChatState() {
        val promptState = ChatAgentState(messages = listOf(ChatLine(4L, "Question", assistant = false)))
        val empty = ChatAcpStateReducer.apply(promptState, AcpEvent.EmptyTurn("s1", "end_turn", "trace"), 5L)
        val completion = ChatAcpStateReducer.apply(empty.state, AcpEvent.TurnCompleted("s1", "end_turn"), empty.nextMessageId)
        assertEquals(2, completion.state.messages.size)
        assertEquals("The agent finished without a reply.", completion.state.messages.last().text)
        assertEquals("trace", completion.state.technicalDetail)
        val failed = ChatAcpStateReducer.apply(completion.state, AcpEvent.TurnFailed("s1", "Agent failed", "details"), completion.nextMessageId)
        assertEquals("Agent failed", failed.state.errorMessage)
        assertEquals("details", failed.state.technicalDetail)

        val partial = ChatAcpStateReducer.apply(promptState, AcpEvent.TextChunk("s1", "Partial answer"), 5L)
        val partialFailure = ChatAcpStateReducer.apply(partial.state, AcpEvent.TurnFailed("s1", "Agent failed", "details"), partial.nextMessageId)
        assertEquals("Partial answer", partialFailure.state.messages.last().text)
        assertFalse(partialFailure.state.messages.last().isStreaming)
        assertEquals("error", partialFailure.state.messages.last().stopReason)
    }

    @Test fun thoughtChunksStayLiveAndShareTheAssistantTurn() {
        val first = ChatAcpStateReducer.apply(ChatAgentState(), AcpEvent.ThoughtChunk("s1", "Plan "), 1L)
        val second = ChatAcpStateReducer.apply(first.state, AcpEvent.ThoughtChunk("s1", "step"), first.nextMessageId)
        val line = second.state.messages.single()
        assertEquals("Plan step", line.thoughtText)
        assertTrue(line.isStreaming)
        assertEquals(2L, second.nextMessageId)
    }

    @Test fun turnCompletionClearsPermissionAndClosesDanglingToolState() {
        val permitted = ChatAcpStateReducer.apply(
            ChatAgentState(),
            AcpEvent.PermissionRequested("request-1", "s1", "Approve?", options = listOf(AcpPermissionOption("allow", "Allow"))),
            1L,
        ).state
        val withTool = ChatAcpStateReducer.apply(
            permitted,
            AcpEvent.ToolCallUpdated("s1", dev.nazatric.kubedroid.agent.acp.AcpToolCallInfo("tool-1", "Write file", status = dev.nazatric.kubedroid.agent.acp.AcpToolStatus.IN_PROGRESS)),
            1L,
        ).state
        val completed = ChatAcpStateReducer.apply(withTool, AcpEvent.TurnCompleted("s1", "end_turn"), 2L).state
        assertEquals(null, completed.permission)
        assertEquals(dev.nazatric.kubedroid.core.agent.AcpToolCallStatus.FAILED, completed.messages.single().toolCalls.single().status)
        assertFalse(completed.messages.single().isStreaming)
    }

    @Test fun liveTextChunksStreamIntoOneAssistantMessageAndPermissionsRemainActionable() {
        var state = ChatAgentState(agentId = AcpAgentSpec.OPENCODE.agentId)
        var nextId = 10L
        val first = ChatAcpStateReducer.apply(state, AcpEvent.TextChunk("s1", "Hello "), nextId)
        state = first.state
        nextId = first.nextMessageId
        val second = ChatAcpStateReducer.apply(state, AcpEvent.TextChunk("s1", "there"), nextId)
        state = second.state
        nextId = second.nextMessageId
        assertEquals(1, state.messages.size)
        assertEquals("Hello there", state.messages.single().text)
        assertEquals(11L, nextId)

        val permission = AcpEvent.PermissionRequested(
            requestId = "request-1",
            sessionId = "s1",
            title = "Write a file",
            options = listOf(AcpPermissionOption("allow", "Allow once")),
        )
        state = ChatAcpStateReducer.apply(state, permission, nextId).state
        assertEquals("request-1", state.permission?.requestId)
        assertEquals("Write a file", state.permission?.title)
        assertEquals("allow", state.permission?.options?.single()?.first)
        state = ChatAcpStateReducer.apply(state, AcpEvent.ConnectionStateChanged(AcpConnectionState.BUSY), nextId).state
        assertEquals(AcpConnectionState.BUSY, state.connection)
    }
}
