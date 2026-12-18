package dev.nazatric.kubedroid.core.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentManagerBatchCheckTest {
    @Test fun parsesOneBinaryResultForEachAgent() {
        val parsed = AgentManagerBatchCheck.parse(true, "opencode=1\nclaude=0\ncodex=1\ngemini=0\n")
        assertEquals(AgentInstallStatus.INSTALLED, parsed[AgentId("opencode")])
        assertEquals(AgentInstallStatus.NOT_INSTALLED, parsed[AgentId("claude-code")])
        assertEquals(AgentInstallStatus.INSTALLED, parsed[AgentId("codex")])
        assertEquals(AgentInstallStatus.NOT_INSTALLED, parsed[AgentId("gemini-cli")])
    }

    @Test fun failedOrTimedOutBatchDoesNotLeaveAnyAgentChecking() {
        val parsed = AgentManagerBatchCheck.parse(false, "Command timed out")
        assertEquals(AgentCatalog.all.size, parsed.size)
        assertEquals(setOf(AgentInstallStatus.ERROR), parsed.values.toSet())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun refreshKeepsLastKnownInstallStatusWhileCheckingAndAfterTransientFailure() = runTest {
        var response = CompletableDeferred(AgentBatchCheckResult(true, "opencode=1\nclaude=0\ncodex=0\ngemini=0"))
        val manager = AgentManager(backgroundScope, AgentInstallProbe { response.await() })
        manager.refresh()
        runCurrent()
        assertEquals(AgentInstallStatus.INSTALLED, manager.statuses.value[AgentId("opencode")])

        response = CompletableDeferred()
        manager.refresh()
        runCurrent()
        assertEquals(AgentInstallStatus.INSTALLED, manager.statuses.value[AgentId("opencode")])
        response.complete(AgentBatchCheckResult(false, "temporary runtime error"))
        runCurrent()
        assertEquals(AgentInstallStatus.INSTALLED, manager.statuses.value[AgentId("opencode")])
    }

    @Test fun incompleteBatchMarksOnlyMissingResultAsError() {
        val parsed = AgentManagerBatchCheck.parse(true, "opencode=1\nclaude=0\ncodex=0\n")
        assertEquals(AgentInstallStatus.ERROR, parsed[AgentId("gemini-cli")])
        assertEquals(AgentInstallStatus.INSTALLED, parsed[AgentId("opencode")])
    }
}
