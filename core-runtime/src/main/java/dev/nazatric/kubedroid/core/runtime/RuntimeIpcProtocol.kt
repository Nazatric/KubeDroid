package dev.nazatric.kubedroid.core.runtime

import android.os.Bundle
import android.os.Message

/** Message codes and safe Bundle conversion shared by the app and private runtime process. */
object RuntimeIpcProtocol {
    const val MSG_REGISTER_CLIENT = 1
    const val MSG_UNREGISTER_CLIENT = 2
    const val MSG_SET_KEEP_AWAKE = 3
    const val MSG_UPDATE_SESSION_COUNT = 4
    const val MSG_REQUEST_STOP = 5
    const val MSG_PING = 6
    const val MSG_STATE_SNAPSHOT = 7

    const val KEY_KEEP_AWAKE = "keep_awake"
    const val KEY_SESSION_COUNT = "session_count"
    const val KEY_STATE = "state"
    const val KEY_STARTED_AT = "started_at"
    const val KEY_ACTIVE_SESSION_COUNT = "active_session_count"
    const val KEY_ERROR = "error_message"

    data class Command(val code: Int, val keepAwake: Boolean? = null, val sessionCount: Int? = null)

    fun commandData(code: Int, value: Boolean? = null, count: Int? = null): Command =
        Command(code, value, count?.coerceAtLeast(0))

    fun command(what: Int, value: Boolean? = null, count: Int? = null): Message =
        commandData(what, value, count).toMessage()

    fun Command.toMessage(): Message = Message.obtain(null, code).apply {
        data = Bundle().apply {
            keepAwake?.let { putBoolean(KEY_KEEP_AWAKE, it) }
            sessionCount?.let { putInt(KEY_SESSION_COUNT, it) }
        }
    }

    fun snapshotMessage(snapshot: RuntimeSnapshot): Message =
        Message.obtain(null, MSG_STATE_SNAPSHOT).apply { data = snapshot.toBundle() }

    fun RuntimeSnapshot.toValues(): Map<String, Any?> = mapOf(
        KEY_STATE to state.name,
        KEY_KEEP_AWAKE to keepAwakeEnabled,
        KEY_STARTED_AT to startedAtEpochMs.coerceAtLeast(0L),
        KEY_ACTIVE_SESSION_COUNT to activeSessionCount.coerceAtLeast(0),
        KEY_ERROR to errorMessage?.take(240),
    )

    fun RuntimeSnapshot.toBundle(): Bundle = Bundle().apply {
        val values = toValues()
        putString(KEY_STATE, values[KEY_STATE] as String)
        putBoolean(KEY_KEEP_AWAKE, values[KEY_KEEP_AWAKE] as Boolean)
        putLong(KEY_STARTED_AT, values[KEY_STARTED_AT] as Long)
        putInt(KEY_ACTIVE_SESSION_COUNT, values[KEY_ACTIVE_SESSION_COUNT] as Int)
        putString(KEY_ERROR, values[KEY_ERROR] as String?)
    }

    fun decodeSnapshot(bundle: Bundle?): RuntimeSnapshot {
        if (bundle == null) return RuntimeSnapshot()
        val values = runCatching {
            mapOf(
                KEY_STATE to bundle.get(KEY_STATE),
                KEY_KEEP_AWAKE to bundle.get(KEY_KEEP_AWAKE),
                KEY_STARTED_AT to bundle.get(KEY_STARTED_AT),
                KEY_ACTIVE_SESSION_COUNT to bundle.get(KEY_ACTIVE_SESSION_COUNT),
                KEY_ERROR to bundle.get(KEY_ERROR),
            )
        }.getOrDefault(emptyMap())
        return decodeSnapshotValues(values)
    }

    fun decodeSnapshotValues(values: Map<String, Any?>): RuntimeSnapshot {
        val stateValue = values[KEY_STATE] as? String
        val state = stateValue?.let { runCatching { RuntimeLifecycleState.valueOf(it) }.getOrNull() }
            ?: RuntimeLifecycleState.STOPPED
        val awake = values[KEY_KEEP_AWAKE] as? Boolean ?: false
        val startedAt = (values[KEY_STARTED_AT] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        val count = (values[KEY_ACTIVE_SESSION_COUNT] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
        val error = (values[KEY_ERROR] as? String)?.take(240)
        return RuntimeSnapshot(state, awake, startedAt, count, error)
    }
}
