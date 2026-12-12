package ai.kubedroid.feature.workspace

import ai.kubedroid.core.agentbridge.EngineId
import ai.kubedroid.core.data.InMemorySecretVault
import android.content.ContextWrapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device report (P0): workspace startup must NEVER crash the process.
 * These tests drive [WorkspaceViewModel] through its guarded entry points
 * with no bootstrapped sandbox (the earliest failure path) and assert
 * every failure lands in the inline `error` banner — an uncaught
 * exception would fail the test.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkspaceViewModelRecoveryTest {

    @Test
    fun `start without a bootstrapped sandbox surfaces an inline error instead of throwing`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                // ContextWrapper(null): the engine==null path returns
                // before any Android API is touched.
                val vm = WorkspaceViewModel(ContextWrapper(null), InMemorySecretVault())

                vm.start()
                advanceUntilIdle()
                val error = vm.error.value
                assertNotNull("inline error expected after start", error)
                assertTrue(
                    "message should mention the engine, got: ${error?.message}",
                    error!!.message.contains("engine", ignoreCase = true),
                )

                // Retry is safe and re-enters the same recoverable path.
                vm.retry()
                advanceUntilIdle()
                assertNotNull(vm.error.value)

                // Every other guarded entry point: none may throw.
                vm.refreshHealth()
                vm.slashCompact()
                vm.switchEngine(EngineId.CLAUDE_CODE)
                vm.submit(OutgoingTurn("/clear"))
                advanceUntilIdle()

                // Dismissing clears the banner without side effects.
                vm.dismissError()
                advanceUntilIdle()
                assertNull(vm.error.value)
            } finally {
                Dispatchers.resetMain()
            }
        }
}
