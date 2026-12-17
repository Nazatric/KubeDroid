package dev.nazatric.kubedroid.core.runtime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger
import android.os.RemoteException
import androidx.core.content.ContextCompat
import dev.nazatric.kubedroid.runtime.service.WorkspaceRuntimeService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A small Messenger client shared by the app's UI state holder. */
class RuntimeServiceClient(context: Context) : ServiceConnection, RuntimeController {
    private val appContext = context.applicationContext
    private val mutableSnapshot = MutableStateFlow(RuntimeSnapshot())
    override val snapshot: StateFlow<RuntimeSnapshot> = mutableSnapshot.asStateFlow()
    private var remote: Messenger? = null
    private var bound = false
    private var desiredKeepAwake = false
    private var desiredSessionCount = 0

    private val callbackMessenger = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what == RuntimeIpcProtocol.MSG_STATE_SNAPSHOT) {
            mutableSnapshot.value = RuntimeIpcProtocol.decodeSnapshot(message.data)
        }
        true
    })

    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
        remote = service?.let(::Messenger)
        send(RuntimeIpcProtocol.command(RuntimeIpcProtocol.MSG_REGISTER_CLIENT).apply { replyTo = callbackMessenger })
        send(RuntimeIpcProtocol.command(RuntimeIpcProtocol.MSG_SET_KEEP_AWAKE, value = desiredKeepAwake))
        send(RuntimeIpcProtocol.command(RuntimeIpcProtocol.MSG_UPDATE_SESSION_COUNT, count = desiredSessionCount))
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        remote = null
        bound = false
        mutableSnapshot.value = RuntimeSnapshot()
    }

    override fun onBindingDied(name: ComponentName?) {
        remote = null
        unbindQuietly()
        mutableSnapshot.value = RuntimeSnapshot()
        connectIfRunning()
    }

    override fun onNullBinding(name: ComponentName?) {
        remote = null
        unbindQuietly()
        mutableSnapshot.value = RuntimeSnapshot()
    }

    /** Attach to an existing service without creating one when the app is opened. */
    override fun connectIfRunning() {
        if (bound) return
        bound = runCatching { appContext.bindService(serviceIntent(), this, 0) }.getOrDefault(false)
    }

    override fun start() {
        mutableSnapshot.value = mutableSnapshot.value.copy(state = RuntimeLifecycleState.STARTING, errorMessage = null)
        try {
            ContextCompat.startForegroundService(appContext, serviceIntent().setAction(WorkspaceRuntimeService.ACTION_START))
            bind(createIfMissing = true)
        } catch (error: SecurityException) {
            mutableSnapshot.value = mutableSnapshot.value.copy(state = RuntimeLifecycleState.ERROR, errorMessage = "Allow background access and try again.")
        } catch (error: IllegalStateException) {
            mutableSnapshot.value = mutableSnapshot.value.copy(state = RuntimeLifecycleState.ERROR, errorMessage = "Try starting the workspace again.")
        } catch (error: RuntimeException) {
            mutableSnapshot.value = mutableSnapshot.value.copy(state = RuntimeLifecycleState.ERROR, errorMessage = "Try starting the workspace again.")
        }
    }

    override fun stop() {
        send(RuntimeIpcProtocol.command(RuntimeIpcProtocol.MSG_REQUEST_STOP))
        if (remote == null) {
            try {
                ContextCompat.startForegroundService(appContext, serviceIntent().setAction(WorkspaceRuntimeService.ACTION_STOP))
            } catch (_: RuntimeException) {
                mutableSnapshot.value = RuntimeSnapshot()
            }
        }
    }

    override fun setKeepAwake(enabled: Boolean) {
        desiredKeepAwake = enabled
        send(RuntimeIpcProtocol.command(RuntimeIpcProtocol.MSG_SET_KEEP_AWAKE, value = enabled))
    }

    override fun updateSessionCount(count: Int) {
        desiredSessionCount = count.coerceAtLeast(0)
        send(RuntimeIpcProtocol.command(RuntimeIpcProtocol.MSG_UPDATE_SESSION_COUNT, count = desiredSessionCount))
    }

    fun close() {
        send(RuntimeIpcProtocol.command(RuntimeIpcProtocol.MSG_UNREGISTER_CLIENT).apply { replyTo = callbackMessenger })
        unbindQuietly()
    }

    private fun bind(createIfMissing: Boolean) {
        if (bound) return
        val flags = if (createIfMissing) Context.BIND_AUTO_CREATE else 0
        bound = runCatching { appContext.bindService(serviceIntent(), this, flags) }.getOrDefault(false)
    }

    private fun send(message: android.os.Message) {
        try {
            remote?.send(message)
        } catch (_: RemoteException) {
            remote = null
            mutableSnapshot.value = RuntimeSnapshot()
        }
    }

    private fun unbindQuietly() {
        if (bound) runCatching { appContext.unbindService(this) }
        bound = false
    }

    private fun serviceIntent() = Intent(appContext, WorkspaceRuntimeService::class.java)
}
