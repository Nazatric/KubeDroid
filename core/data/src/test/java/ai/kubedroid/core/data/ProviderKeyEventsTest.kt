package ai.kubedroid.core.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

/** P1.3: a vault mutation must reach WorkspaceViewModel's restart hook. */
class ProviderKeyEventsTest {

    @Test
    fun `keysChanged wakes collectors`() = runTest {
        var received = 0
        val job = launch { ProviderKeyEvents.events.collect { received += 1 } }
        // SharedFlow with no replay: subscribe first, then emit.
        kotlinx.coroutines.yield()
        ProviderKeyEvents.keysChanged()
        kotlinx.coroutines.yield()
        assertTrue("collector must observe the key event", received >= 1)
        job.cancel()
    }
}
