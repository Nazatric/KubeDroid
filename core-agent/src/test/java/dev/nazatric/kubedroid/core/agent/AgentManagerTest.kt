package dev.nazatric.kubedroid.core.agent

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgentManagerTest {
    @Test fun concurrentRefreshRequestsShareOneProbePass() = runTest {
        var probes = 0
        val manager = AgentManager(backgroundScope, AgentInstallProbe { probes++; AgentBatchCheckResult(true, "opencode=0\nclaude=0\ncodex=0\ngemini=0\n") })
        val first = manager.refresh()
        val repeated = manager.refresh()
        assertEquals(first, repeated)
        first.join()
        assertEquals(AgentCatalog.all.size, probes)
    }

    @Test fun probeFailuresUseVisibleErrorState() = runTest {
        val manager = AgentManager(backgroundScope, AgentInstallProbe { throw IllegalStateException("runtime unavailable") })
        manager.refresh().join()
        assertEquals(AgentCatalog.all.size, manager.statuses.value.size)
        assertEquals(setOf(AgentInstallStatus.ERROR), manager.statuses.value.values.toSet())
    }

    @Test fun statusStaysCheckingUntilProbeConfirmsAndRefreshesInstalledState() = runTest {
        var opencodeInstalled = false
        val manager = AgentManager(backgroundScope, AgentInstallProbe {
            val installed = if (opencodeInstalled) 1 else 0
            AgentBatchCheckResult(true, "opencode=${'$'}installed\nclaude=0\ncodex=0\ngemini=0\n")
        })
        assertEquals(AgentInstallStatus.CHECKING, manager.statuses.value[AgentId("opencode")])
        manager.refresh().join()
        assertEquals(AgentInstallStatus.NOT_INSTALLED, manager.statuses.value[AgentId("opencode")])
        opencodeInstalled = true
        manager.refresh().join()
        assertEquals(AgentInstallStatus.INSTALLED, manager.statuses.value[AgentId("opencode")])
    }
}
