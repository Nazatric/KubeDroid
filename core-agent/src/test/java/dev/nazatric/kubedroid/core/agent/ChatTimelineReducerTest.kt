package dev.nazatric.kubedroid.core.agent

import dev.nazatric.kubedroid.agent.acp.AcpEvent
import dev.nazatric.kubedroid.agent.acp.AcpPlanEntry
import dev.nazatric.kubedroid.agent.acp.AcpToolCallInfo
import dev.nazatric.kubedroid.agent.acp.AcpToolStatus
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatTimelineReducerTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun streamsThoughtsToolsPlansTextAndCompletionIntoOneAssistantTurn() {
        var turn = AssistantTurn(id = "turn-1", agentName = "OpenCode")
        turn = ChatTimelineReducer.apply(turn, AcpEvent.ThoughtChunk("s1", "Checking the project. "))
        turn = ChatTimelineReducer.apply(turn, AcpEvent.ToolCallUpdated("s1", AcpToolCallInfo("tool-1", "Read file", "read", AcpToolStatus.IN_PROGRESS)))
        turn = ChatTimelineReducer.apply(turn, AcpEvent.ToolCallUpdated("s1", AcpToolCallInfo("tool-1", "Read file", "read", AcpToolStatus.COMPLETED, "diff --git a/a b/a\n+hello")))
        turn = ChatTimelineReducer.apply(turn, AcpEvent.PlanUpdated("s1", listOf(AcpPlanEntry("Inspect", "completed"), AcpPlanEntry("Edit", "in_progress"))))
        turn = ChatTimelineReducer.apply(turn, AcpEvent.TextChunk("s1", "Done."))
        turn = ChatTimelineReducer.apply(turn, AcpEvent.TurnCompleted("s1", "end_turn"))

        assertEquals("Checking the project. ", turn.thoughtText)
        assertEquals(1, turn.toolCalls.size)
        assertEquals(AcpToolCallStatus.COMPLETED, turn.toolCalls.single().status)
        assertTrue(turn.toolCalls.single().diffText.orEmpty().contains("+hello"))
        assertEquals(listOf(TimelinePlanStep("Inspect", "completed"), TimelinePlanStep("Edit", "in_progress")), turn.planSteps)
        assertEquals("Done.", turn.text)
        assertFalse(turn.isStreaming)
        assertEquals("end_turn", turn.stopReason)
    }

    @Test
    fun turnCompletionClosesToolCallsThatNeverReportedAnEndState() {
        val turn = AssistantTurn(id = "turn-2", toolCalls = listOf(
            TimelineToolCall("pending", "Queued", status = AcpToolCallStatus.PENDING),
            TimelineToolCall("running", "Working", status = AcpToolCallStatus.IN_PROGRESS),
            TimelineToolCall("done", "Finished", status = AcpToolCallStatus.COMPLETED),
        ))
        val completed = ChatTimelineReducer.apply(turn, AcpEvent.TurnCompleted("s1", "end_turn"))
        assertEquals(AcpToolCallStatus.FAILED, completed.toolCalls[0].status)
        assertEquals(AcpToolCallStatus.FAILED, completed.toolCalls[1].status)
        assertEquals("Turn ended before this action finished", completed.toolCalls[0].summary)
        assertEquals(AcpToolCallStatus.COMPLETED, completed.toolCalls[2].status)
    }

    @Test
    fun olderPhaseMessagesDeserializeWithTimelineDefaults() {
        val directory = temporaryFolder.newFolder("legacy-state")
        File(directory, WorkspaceStateStore.STATE_FILE_NAME).writeText(
            """{"darkTheme":true,"keepAwake":false,"activeSessionId":"s1","sessions":[{"id":"s1","title":"Session 1","messages":[{"id":4,"text":"Earlier chat","role":"assistant"}]}]}""",
        )
        val message = WorkspaceStateStore(directory).load().sessions.single().messages.single()
        assertEquals("Earlier chat", message.text)
        assertEquals("assistant", message.role)
        assertEquals(null, message.agentName)
        assertEquals(null, message.modelName)
        assertEquals("", message.thoughtText)
        assertTrue(message.toolCalls.isEmpty())
        assertTrue(message.planSteps.isEmpty())
        assertFalse(message.isStreaming)
        assertEquals(null, message.stopReason)
    }
}
