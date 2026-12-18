package dev.nazatric.kubedroid

import dev.nazatric.kubedroid.agent.acp.AcpConnectionState
import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.acp.AcpPermissionOption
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
