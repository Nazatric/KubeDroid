package dev.nazatric.kubedroid.core.runtime

/** Runtime states intentionally contain no Android framework types. */
enum class RuntimeLifecycleState { STOPPED, STARTING, RUNNING, STOPPING, ERROR }

data class RuntimeSnapshot(
    val state: RuntimeLifecycleState = RuntimeLifecycleState.STOPPED,
    val keepAwakeEnabled: Boolean = false,
    val startedAtEpochMs: Long = 0L,
    val activeSessionCount: Int = 0,
    val errorMessage: String? = null,
)

class RuntimeServiceStateMachine(initial: RuntimeSnapshot = RuntimeSnapshot()) {
    var snapshot: RuntimeSnapshot = initial
        private set

    fun onStartRequested(): RuntimeSnapshot {
        if (snapshot.state == RuntimeLifecycleState.STOPPED || snapshot.state == RuntimeLifecycleState.ERROR) {
            snapshot = snapshot.copy(state = RuntimeLifecycleState.STARTING, startedAtEpochMs = 0L, errorMessage = null)
        }
        return snapshot
    }

    fun onForegroundReady(nowMs: Long): RuntimeSnapshot {
        if (snapshot.state == RuntimeLifecycleState.STARTING) {
            snapshot = snapshot.copy(state = RuntimeLifecycleState.RUNNING, startedAtEpochMs = nowMs, errorMessage = null)
        }
        return snapshot
    }

    fun onKeepAwakeChanged(enabled: Boolean): RuntimeSnapshot {
        snapshot = snapshot.copy(keepAwakeEnabled = enabled)
        return snapshot
    }

    fun onSessionCountChanged(count: Int): RuntimeSnapshot {
        snapshot = snapshot.copy(activeSessionCount = count.coerceAtLeast(0))
        return snapshot
    }

    fun onStopRequested(): RuntimeSnapshot {
        if (snapshot.state == RuntimeLifecycleState.STARTING || snapshot.state == RuntimeLifecycleState.RUNNING || snapshot.state == RuntimeLifecycleState.ERROR) {
            snapshot = snapshot.copy(state = RuntimeLifecycleState.STOPPING)
        }
        return snapshot
    }

    fun onStopped(): RuntimeSnapshot {
        snapshot = snapshot.copy(state = RuntimeLifecycleState.STOPPED, startedAtEpochMs = 0L, errorMessage = null)
        return snapshot
    }

    fun onFailure(reason: String): RuntimeSnapshot {
        snapshot = snapshot.copy(state = RuntimeLifecycleState.ERROR, startedAtEpochMs = 0L, errorMessage = reason.take(240))
        return snapshot
    }
}
