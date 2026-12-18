package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.acp.AcpPermissionOption
import dev.nazatric.kubedroid.agent.acp.AcpModelInfo
import dev.nazatric.kubedroid.agent.acp.AcpSlashCommand
import dev.nazatric.kubedroid.core.agent.AcpAgentSpec
import dev.nazatric.kubedroid.core.agent.AgentInstallStatus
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
            AcpEvent.SessionReady("s1", availableModels = listOf(AcpModelInfo("m1", "Model One")), currentModelId = "m1"),
            1L,
        ).state
        assertEquals("m1", ready.currentModelId)
        assertEquals("Model One", ready.availableModels.single().name)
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
