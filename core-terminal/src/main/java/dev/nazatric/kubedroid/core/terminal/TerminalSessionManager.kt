package dev.nazatric.kubedroid.core.terminal

import android.content.Context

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
    private val sessions = TerminalSessionRegistry<TerminalSessionController>(
        create = { sessionId ->
            TerminalSessionController(
                launchSpec = launchSpecProvider(sessionId),
                clipboardCopy = clipboardCopy,
                initialColorScheme = initialColorScheme(),
            ).also { it.start() }
        },
        dispose = TerminalSessionController::close,
    )

    fun session(sessionId: String): TerminalSessionController = sessions.session(sessionId)

    override fun closeSession(sessionId: String) = sessions.closeSession(sessionId)

    /** Sends a command to the existing shell, starting it only when this session has never been opened. */
    fun sendToSession(sessionId: String, command: String) {
        session(sessionId).sendAfterStartup(command)
    }

    override fun restartAll() {
        sessions.snapshot().forEach { (sessionId, controller) -> controller.restartWith(launchSpecProvider(sessionId)) }
    }

    fun closeAll() = sessions.closeAll()

    override fun close() = closeAll()
}
