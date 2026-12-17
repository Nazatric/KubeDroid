package dev.nazatric.kubedroid.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuntimeServiceStateMachineTest {
    @Test
    fun followsFullLifecycle() {
        val machine = RuntimeServiceStateMachine()
        assertEquals(RuntimeLifecycleState.STOPPED, machine.snapshot.state)
        assertEquals(RuntimeLifecycleState.STARTING, machine.onStartRequested().state)
        val running = machine.onForegroundReady(1234L)
        assertEquals(RuntimeLifecycleState.RUNNING, running.state)
        assertEquals(1234L, running.startedAtEpochMs)
        assertEquals(RuntimeLifecycleState.STOPPING, machine.onStopRequested().state)
        assertEquals(RuntimeLifecycleState.STOPPED, machine.onStopped().state)
        assertEquals(0L, machine.snapshot.startedAtEpochMs)
    }

    @Test
    fun repeatedStartsAndStopsAreIdempotent() {
        val machine = RuntimeServiceStateMachine()
        machine.onStartRequested()
        machine.onStartRequested()
        assertEquals(RuntimeLifecycleState.STARTING, machine.snapshot.state)
        machine.onForegroundReady(10L)
        machine.onStartRequested()
        assertEquals(RuntimeLifecycleState.RUNNING, machine.snapshot.state)
        machine.onStopRequested()
        machine.onStopRequested()
        assertEquals(RuntimeLifecycleState.STOPPING, machine.snapshot.state)
        machine.onStopped()
        machine.onStopped()
        assertEquals(RuntimeLifecycleState.STOPPED, machine.snapshot.state)
    }

    @Test
    fun preferencesAndCountsSurviveLifecycleChanges() {
        val machine = RuntimeServiceStateMachine()
        machine.onKeepAwakeChanged(true)
        machine.onSessionCountChanged(4)
        machine.onStartRequested()
        machine.onForegroundReady(500L)
        machine.onSessionCountChanged(-2)
        machine.onStopped()
        assertEquals(true, machine.snapshot.keepAwakeEnabled)
        assertEquals(0, machine.snapshot.activeSessionCount)
        machine.onStartRequested()
        machine.onForegroundReady(900L)
        assertEquals(true, machine.snapshot.keepAwakeEnabled)
        assertEquals(900L, machine.snapshot.startedAtEpochMs)
    }

    @Test
    fun failuresAndTimeoutsCanRecoverToStopped() {
        val machine = RuntimeServiceStateMachine()
        val error = machine.onFailure("start failed")
        assertEquals(RuntimeLifecycleState.ERROR, error.state)
        assertEquals("start failed", error.errorMessage)
        machine.onStopped()
        assertEquals(RuntimeLifecycleState.STOPPED, machine.snapshot.state)
        assertNull(machine.snapshot.errorMessage)
        machine.onStartRequested()
        machine.onForegroundReady(2L)
        machine.onStopRequested()
        machine.onStopped()
        assertEquals(RuntimeLifecycleState.STOPPED, machine.snapshot.state)
    }
}
