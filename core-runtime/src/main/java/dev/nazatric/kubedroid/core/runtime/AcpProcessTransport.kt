package dev.nazatric.kubedroid.core.runtime

import dev.nazatric.kubedroid.agent.acp.AcpAgentCapability
import dev.nazatric.kubedroid.agent.acp.AcpJsonRpcCodec
import dev.nazatric.kubedroid.agent.acp.AcpTransport
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** ACP stdio subprocess launched inside the selected Linux rootfs and workspace bind. */
class AcpProcessTransport private constructor(
    private val process: Process,
    private val redactText: (String) -> String,
    private val diagnostic: (String, String) -> Unit,
) : AcpTransport {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val incoming = Channel<String>(Channel.BUFFERED)
    private val outgoing = Channel<String>(Channel.UNLIMITED)
    private val diagnostics = ArrayDeque<String>(STDERR_LINES)
    private var stderrLogCount = 0
    private val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
    override val incomingLines: Flow<String> = incoming.receiveAsFlow()

    init {
        scope.launch {
            try {
                for (line in outgoing) {
                    writer.write(line)
                    writer.newLine()
                    writer.flush()
                }
            } catch (_: Exception) {
                outgoing.close()
            }
        }
        scope.launch {
            runCatching {
                process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        diagnostic("rx", AcpJsonRpcCodec().redactedFrameSummary(line, MAX_DIAGNOSTIC_CHARS))
                        incoming.send(line)
                    }
                }
            }.onFailure { incoming.close(it) }
                .onSuccess { incoming.close() }
        }
        scope.launch {
            runCatching {
                process.errorStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        val safeLine = redactText(line).take(MAX_DIAGNOSTIC_CHARS)
                        synchronized(diagnostics) {
                            if (diagnostics.size == STDERR_LINES) diagnostics.removeFirst()
                            diagnostics.addLast(safeLine)
                        }
                        if (stderrLogCount++ < MAX_LOGGED_STDERR_LINES) diagnostic("stderr", safeLine)
                    }
                }
            }
        }
    }

    override suspend fun sendLine(line: String) {
        diagnostic("tx", AcpJsonRpcCodec().redactedFrameSummary(line, MAX_DIAGNOSTIC_CHARS))
        try { outgoing.send(line) } catch (_: ClosedSendChannelException) { error("Agent process is no longer available") }
    }

    override fun stderrTail(maxLines: Int): List<String> = synchronized(diagnostics) { diagnostics.toList().takeLast(maxLines.coerceAtLeast(0)) }

    override fun redact(value: String): String = redactText(value)

    fun diagnosticTail(): List<String> = stderrTail(STDERR_LINES)

    override fun close() {
        outgoing.close()
        runCatching { writer.close() }
        if (process.isAlive) {
            process.destroy()
            runCatching {
                if (!process.waitFor(300, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    process.waitFor(1, TimeUnit.SECONDS)
                }
            }
        }
        incoming.close()
        scope.cancel()
    }

    companion object {
        private const val STDERR_LINES = 50
        private const val MAX_DIAGNOSTIC_CHARS = 1_024
        private const val MAX_LOGGED_STDERR_LINES = 200

        fun launch(
            linux: LinuxEnvironmentController,
            agent: AcpAgentCapability,
            workspaceDirectory: File,
            environment: Map<String, String>,
            redact: (String) -> String,
            diagnostic: (String, String) -> Unit = { _, _ -> },
        ): AcpProcessTransport {
            require(agent.supportsAcp && agent.command.isNotEmpty()) { "This agent uses Terminal mode" }
            require(workspaceDirectory.isDirectory) { "Project folder is missing" }
            val command = agent.command.joinToString(" ") { shellQuote(it) }
            val spec = linux.commandSpec("exec $command", workspaceDirectory, environment)
            val process = ProcessBuilder(spec.argumentVector().toList()).apply {
                directory(File(spec.workingDir))
                environment().apply { clear(); putAll(spec.environment) }
                redirectErrorStream(false)
            }.start()
            diagnostic("spawn", "agent=${agent.agentId} command=stdio")
            return AcpProcessTransport(process, redact, diagnostic)
        }

        private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
    }
}
