package ai.kubedroid.core.agentbridge

import ai.kubedroid.core.data.SecretVault
import ai.kubedroid.core.data.VaultKeys
import ai.kubedroid.core.sandbox.ContainerRunner
import ai.kubedroid.core.sandbox.EngineChoice
import ai.kubedroid.core.sandbox.McpEndpoint
import ai.kubedroid.core.sandbox.SandboxCommand
import ai.kubedroid.core.sandbox.SandboxPaths
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Claude Code headless (`claude -p`, stream-json both ends — RESEARCH §5b,
 * ARCHITECTURE §5). One child process per assistant turn: stdin receives the
 * user message as NDJSON, stdout is parsed by [ClaudeStreamParser], and the
 * session id from `result`/`system` lines becomes the `--resume` handle for
 * the next turn. Cancelling the flow destroys the child — pause/stop never
 * leaves orphans.
 */
class ClaudeCodeAdapter(
    private val paths: SandboxPaths,
    private val engine: EngineChoice,
    private val vault: SecretVault,
    private val spawn: (ai.kubedroid.core.sandbox.ContainerCommand) -> Process =
        { command ->
            // M6: children ride the single guest session when it is live —
            // never a second engine exec against the leased store.
            ai.kubedroid.core.sandbox.GuestSession.spawnFor(command)
                ?: command.processBuilder.start()
        },
) : AgentEngine {

    override val id: EngineId = EngineId.CLAUDE_CODE

    private var bootVersion: String? = null
    private var sharedBrainNote: String? = null
    private var lastError: String? = null
    private var activeProcess: Process? = null
    private var activeSessionId: String? = null

    override suspend fun boot(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val command = SandboxCommand.inEngine(
                paths,
                engine,
                listOf("claude", "--version"),
                claudeEnv(),
            )
            val process = spawn(command)
            val output = process.inputStream.bufferedReader().readText() +
                process.errorStream.bufferedReader().readText()
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("claude --version timed out after 30s")
            }
            if (process.exitValue() != 0) {
                error("claude --version exited ${process.exitValue()}: ${output.take(400)}")
            }
            bootVersion = output.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
                ?: "claude"
            sharedBrainNote = runCatching {
                val report = SharedBrainSync.sync(
                    runner = ContainerRunner(paths),
                    engine = engine,
                    mcpUrl = McpEndpoint.url,
                    mcpToken = McpEndpoint.token,
                )
                "shared brain: ${report.skills} · ${report.brain}"
            }.getOrElse {
                "shared brain: ${it.message ?: it::class.java.simpleName}"
            }
            lastError = null
        }.onFailure { lastError = it.message ?: it::class.java.simpleName }
    }

    private suspend fun claudeEnv(): Map<String, String> {
        val apiKey = vault.get(VaultKeys.ANTHROPIC_API_KEY)
        val env = if (apiKey.isNullOrBlank()) mutableMapOf()
        else mutableMapOf("ANTHROPIC_API_KEY" to apiKey)
        env += McpEndpoint.launchEnv()
        return env
    }

    /**
     * Claude exposes no model-list endpoint; these are the documented CLI
     * aliases (`--model <alias|full-name>`). Free=no — keys come from the
     * vault or the container's OAuth material.
     */
    override suspend fun listModels(): List<ModelRef> = listOf(
        ModelRef(
            "anthropic", "sonnet", "Claude Sonnet",
            isFree = false, contextWindow = null, reasoning = true,
            engine = EngineId.CLAUDE_CODE,
            authSource = AuthSource.ACCOUNT,
        ),
        ModelRef(
            "anthropic", "opus", "Claude Opus",
            isFree = false, contextWindow = null, reasoning = true,
            engine = EngineId.CLAUDE_CODE,
            authSource = AuthSource.ACCOUNT,
        ),
        ModelRef(
            "anthropic", "haiku", "Claude Haiku",
            isFree = false, contextWindow = null, reasoning = false,
            engine = EngineId.CLAUDE_CODE,
            authSource = AuthSource.ACCOUNT,
        ),
    )

    override suspend fun newSession(projectDir: String): String {
        activeSessionId = null
        return UUID.randomUUID().toString()
    }

    override fun send(
        sessionId: String,
        text: String,
        model: ModelRef?,
        effort: ReasoningEffort?,
        mode: AgentMode,
        // The claude CLI stream-json input takes text only — attachments
        // are not forwarded here (never fake an image the model can't see).
        files: List<String>,
    ): Flow<AgentEvent> = flow {
        val running = activeProcess
        if (running != null && running.isAlive) {
            emit(
                AgentEvent.Failed(
                    code = "claude_busy",
                    detail = "a claude turn is still running — abort it before sending again",
                    retryable = false,
                ),
            )
            return@flow
        }
        val resumeTarget = activeSessionId ?: sessionId
        val freshSession = activeSessionId == null
        val args = buildList {
            add("--input-format"); add("stream-json")
            add("--output-format"); add("stream-json")
            add("--verbose")
            add("--include-partial-messages")
            add("--replay-user-messages")
            add("--permission-mode")
            add(if (mode == AgentMode.PLAN) "plan" else "bypassPermissions")
            if (freshSession) {
                add("--session-id"); add(resumeTarget)
            } else {
                add("--resume"); add(resumeTarget)
            }
            if (model != null) {
                add("--model"); add(model.id)
            }
            if (effort != null && effort != ReasoningEffort.OFF) {
                add("--effort"); add(effort.id)
            }
        }
        val command = SandboxCommand.claudePrint(paths, engine, args, claudeEnv())
        val process = try {
            spawn(command)
        } catch (error: Exception) {
            emit(
                AgentEvent.Failed(
                    code = "claude_spawn",
                    detail = error.message ?: error::class.java.simpleName,
                    retryable = true,
                ),
            )
            return@flow
        }
        activeProcess = process
        val stderr = StringBuilder()
        Thread {
            try {
                process.errorStream.bufferedReader().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        synchronized(stderr) {
                            if (stderr.length < 4_000) stderr.appendLine(line)
                        }
                    }
                }
            } catch (_: Exception) {
                // Stream closed with the process.
            }
        }.apply { isDaemon = true; name = "claude-stderr" }.start()

        emit(AgentEvent.Started(resumeTarget))
        val parser = ClaudeStreamParser()
        var sawCompletion = false
        try {
            OutputStreamWriter(process.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(userMessageLine(text))
                writer.write("\n")
                writer.flush()
            }
            process.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    for (event in parser.parse(line)) {
                        if (event is AgentEvent.Completed || event is AgentEvent.Failed) {
                            sawCompletion = true
                        }
                        if (event is AgentEvent.Started || event is AgentEvent.Completed) {
                            parser.sessionId?.let { activeSessionId = it }
                        }
                        emit(event)
                    }
                }
            }
            val exit = process.waitFor()
            if (!sawCompletion) {
                val err = synchronized(stderr) { stderr.toString().take(600) }
                emit(
                    AgentEvent.Failed(
                        code = "claude_exit_$exit",
                        detail = if (err.isNotEmpty()) err else "claude exited without a result event",
                        retryable = true,
                    ),
                )
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            process.destroyForcibly()
            throw cancelled
        } finally {
            if (process.isAlive) process.destroyForcibly()
            if (activeProcess === process) activeProcess = null
        }
    }.flowOn(Dispatchers.IO)

    /** stream-json user input line (RESEARCH §5b input format). */
    private fun userMessageLine(text: String): String = buildString {
        append("{\"type\":\"user\",\"message\":{\"role\":\"user\",\"content\":[")
        append("{\"type\":\"text\",\"text\":")
        append(OpenCodeProtocol.jsonString(text))
        append("}]}}")
    }

    override suspend fun abort(sessionId: String) = withContext(Dispatchers.IO) {
        activeProcess?.let { process ->
            process.destroy()
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        activeProcess = null
    }

    override suspend fun resume(sessionId: String): String = sessionId

    override suspend fun health(): Health {
        val version = bootVersion ?: return Health.Down(lastError ?: "claude not booted")
        val note = sharedBrainNote
        return Health.Up(if (note == null) version else "$version · $note")
    }

    override suspend fun shutdown() = abort("")
}
