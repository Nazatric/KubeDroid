package dev.nazatric.kubedroid.core.terminal

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

fun interface TerminalSessionDisposer {
    fun closeSession(sessionId: String)
    fun restartAll() {}
}

/** App-owned registry: tab changes detach the view, not the shell or its scrollback. */
class TerminalSessionManager(
    context: Context,
    private val clipboardCopy: (String) -> Unit = {},
    private val launchSpecProvider: (String) -> PtyLaunchSpec = { PtyLaunchSpec.localWorkspace(context.applicationContext.filesDir) },
    private val initialColorScheme: () -> TerminalColorScheme = { TerminalColorSchemes.dark },
) : TerminalSessionDisposer, AutoCloseable {
    private val appContext = context.applicationContext
    private val sessions = ConcurrentHashMap<String, TerminalSessionController>()

    fun session(sessionId: String): TerminalSessionController = sessions.computeIfAbsent(sessionId) {
        TerminalSessionController(
            launchSpec = launchSpecProvider(it),
            clipboardCopy = clipboardCopy,
            initialColorScheme = initialColorScheme(),
        ).also { it.start() }
    }

    override fun closeSession(sessionId: String) {
        sessions.remove(sessionId)?.close()
    }

    /** Sends a command to the existing shell, starting it only when this session has never been opened. */
    fun sendToSession(sessionId: String, command: String) {
        session(sessionId).sendAfterStartup(command)
    }

    override fun restartAll() {
        sessions.forEach { (sessionId, controller) -> controller.restartWith(launchSpecProvider(sessionId)) }
    }

    fun closeAll() {
        sessions.keys.toList().forEach(::closeSession)
    }

    override fun close() = closeAll()
}
