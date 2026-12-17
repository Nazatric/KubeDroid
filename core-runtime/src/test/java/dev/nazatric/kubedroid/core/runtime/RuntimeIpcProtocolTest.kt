package dev.nazatric.kubedroid.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeIpcProtocolTest {
    @Test
    fun declaresEveryCommandCodeAndEncodesCommandValues() {
        val codes = listOf(
            RuntimeIpcProtocol.MSG_REGISTER_CLIENT,
            RuntimeIpcProtocol.MSG_UNREGISTER_CLIENT,
            RuntimeIpcProtocol.MSG_SET_KEEP_AWAKE,
            RuntimeIpcProtocol.MSG_UPDATE_SESSION_COUNT,
            RuntimeIpcProtocol.MSG_REQUEST_STOP,
            RuntimeIpcProtocol.MSG_PING,
            RuntimeIpcProtocol.MSG_STATE_SNAPSHOT,
        )
        assertEquals(codes.size, codes.toSet().size)
        assertEquals(1, codes.first())
        assertEquals(7, codes.last())

        val awake = RuntimeIpcProtocol.commandData(RuntimeIpcProtocol.MSG_SET_KEEP_AWAKE, value = true)
        assertEquals(true, awake.keepAwake)
        assertNull(awake.sessionCount)
        val sessions = RuntimeIpcProtocol.commandData(RuntimeIpcProtocol.MSG_UPDATE_SESSION_COUNT, count = 3)
        assertEquals(3, sessions.sessionCount)
        assertEquals(0, RuntimeIpcProtocol.commandData(RuntimeIpcProtocol.MSG_UPDATE_SESSION_COUNT, count = -9).sessionCount)
        codes.dropLast(1).forEach { code -> assertEquals(code, RuntimeIpcProtocol.commandData(code).code) }
    }

    @Test
    fun roundTripsAllSnapshotFields() {
        val snapshot = RuntimeSnapshot(
            state = RuntimeLifecycleState.RUNNING,
            keepAwakeEnabled = true,
            startedAtEpochMs = 987654321L,
            activeSessionCount = 12,
            errorMessage = "",
        )
        val values = RuntimeIpcProtocol.run { snapshot.toValues() }
        assertEquals(snapshot, RuntimeIpcProtocol.decodeSnapshotValues(values))
        assertTrue(values.containsKey(RuntimeIpcProtocol.KEY_ERROR))
    }

    @Test
    fun safelyDecodesEmptyMalformedAndEdgeValues() {
        assertEquals(RuntimeSnapshot(), RuntimeIpcProtocol.decodeSnapshotValues(emptyMap()))
        val malformed = RuntimeIpcProtocol.decodeSnapshotValues(
            mapOf(
                RuntimeIpcProtocol.KEY_STATE to "NOT_A_STATE",
                RuntimeIpcProtocol.KEY_KEEP_AWAKE to "yes",
                RuntimeIpcProtocol.KEY_STARTED_AT to -10,
                RuntimeIpcProtocol.KEY_ACTIVE_SESSION_COUNT to -3,
                RuntimeIpcProtocol.KEY_ERROR to "x".repeat(300),
            ),
        )
        assertEquals(RuntimeLifecycleState.STOPPED, malformed.state)
        assertEquals(false, malformed.keepAwakeEnabled)
        assertEquals(0L, malformed.startedAtEpochMs)
        assertEquals(0, malformed.activeSessionCount)
        assertEquals(240, malformed.errorMessage?.length)

        val edge = RuntimeSnapshot(activeSessionCount = -1, startedAtEpochMs = -1L, errorMessage = "z".repeat(300))
        val normalized = RuntimeIpcProtocol.decodeSnapshotValues(RuntimeIpcProtocol.run { edge.toValues() })
        assertEquals(0, normalized.activeSessionCount)
        assertEquals(0L, normalized.startedAtEpochMs)
        assertEquals(240, normalized.errorMessage?.length)
    }
}
