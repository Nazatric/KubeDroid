package dev.nazatric.kubedroid.core.terminal

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

fun interface TerminalSessionDisposer {
    fun closeSession(sessionId: String)
}

/** App-owned registry: tab changes detach the view, not the shell or its scrollback. */
class TerminalSessionManager(
    context: Context,
    private val clipboardCopy: (String) -> Unit = {},
) : TerminalSessionDisposer, AutoCloseable {
    private val appContext = context.applicationContext
    private val sessions = ConcurrentHashMap<String, TerminalSessionController>()

    fun session(sessionId: String): TerminalSessionController = sessions.computeIfAbsent(sessionId) {
        TerminalSessionController(
            launchSpec = PtyLaunchSpec.localWorkspace(appContext.filesDir),
            clipboardCopy = clipboardCopy,
        ).also { it.start() }
    }

    override fun closeSession(sessionId: String) {
        sessions.remove(sessionId)?.close()
    }

    fun closeAll() {
        sessions.keys.toList().forEach(::closeSession)
    }

    override fun close() = closeAll()
}
