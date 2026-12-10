package ai.kubedroid.core.sandbox

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Result of a container command: exit code plus captured combined output. */
data class ContainerResult(val exitCode: Long, val output: String) {
    val succeeded: Boolean get() = exitCode == 0L
}

/**
 * Executes commands inside the chosen engine (Shroot or PRoot), streaming
 * combined output so stages can surface live technical detail. Cancellation
 * destroys the child process — pause/stop never leaves orphans.
 */
class ContainerRunner(private val paths: SandboxPaths) {

    suspend fun run(
        engine: EngineChoice,
        command: List<String>,
        timeoutMs: Long,
        onLine: ((String) -> Unit)? = null,
    ): ContainerResult = withContext(Dispatchers.IO) {
        val container = when (engine) {
            EngineChoice.SHROOT ->
                SandboxCommand.shroot(paths, command, paths.shrootRuntimeDir())
            EngineChoice.PROOT -> SandboxCommand.proot(paths, command)
        }
        val process = container.processBuilder.start()
        val output = StringBuilder()
        try {
            process.inputStream.bufferedReader().use { reader ->
                while (isActive) {
                    val line = reader.readLine() ?: break
                    if (onLine != null) onLine(line)
                    if (output.length < MAX_CAPTURE) output.appendLine(line)
                }
            }
            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                throw IOException(
                    "container command timed out after ${timeoutMs}ms: " +
                        "${command.joinToString(" ").take(200)}",
                )
            }
            ContainerResult(process.exitValue().toLong(), output.toString().trim())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    /** Runs `sh -c <script>` inside the container with live line streaming. */
    suspend fun sh(
        engine: EngineChoice,
        script: String,
        timeoutMs: Long,
        onLine: ((String) -> Unit)? = null,
    ): ContainerResult = run(engine, listOf("sh", "-c", script), timeoutMs, onLine)

    companion object {
        private const val MAX_CAPTURE = 32 * 1024
    }
}

/**
 * Long-lived Xvfb :1 + openbox supervisor. The two children are plain host
 * processes launched through the engine; [stopAll] guarantees they die with
 * the sandbox (service stop, process death, or Stop action).
 */
class SandboxSupervisor(private val paths: SandboxPaths) {

    @Volatile
    private var xvfb: Process? = null

    @Volatile
    private var openbox: Process? = null

    @Volatile
    var desktopDetail: String = ""
        private set

    /** True while both desktop children are alive. */
    fun desktopAlive(): Boolean =
        xvfb?.isAlive == true && openbox?.isAlive == true

    /**
     * Starts Xvfb on :1, waits for its socket, then starts openbox on
     * DISPLAY=:1. Returns once the X socket exists or throws with the
     * captured failure detail.
     */
    suspend fun startDesktop(engine: EngineChoice, runner: ContainerRunner) {
        stopDesktop()
        spawn(
            engine,
            listOf("Xvfb", ":1", "-screen", "0", "1600x2400x24", "-nolisten", "tcp"),
            onStarted = { xvfb = it },
        )
        // Wait for the X11 socket to appear inside the container.
        val socketReady = waitUntil(timeoutMs = 20_000) {
            runner.sh(engine, "test -S /tmp/.X11-unix/X1", 5_000).succeeded
        }
        if (!socketReady) {
            stopDesktop()
            throw IOException("Xvfb did not create /tmp/.X11-unix/X1 within 20s")
        }
        spawn(
            engine,
            listOf("openbox"),
            environment = mapOf("DISPLAY" to ":1"),
            onStarted = { openbox = it },
        )
        val openboxUp = waitUntil(timeoutMs = 10_000) {
            openbox?.isAlive == true && runner.sh(
                engine,
                "test -n \"$(ls /tmp/.X11-unix/ 2>/dev/null)\"",
                5_000,
            ).succeeded
        }
        if (!openboxUp) {
            stopDesktop()
            throw IOException("openbox failed to come up on DISPLAY=:1")
        }
        desktopDetail = "Xvfb :1 1600x2400x24 + openbox (pid ${xvfb?.pid() ?: "?"} / ${openbox?.pid() ?: "?"})"
    }

    private suspend fun spawn(
        engine: EngineChoice,
        command: List<String>,
        environment: Map<String, String> = emptyMap(),
        onStarted: (Process) -> Unit,
    ) {
        val container = when (engine) {
            EngineChoice.SHROOT ->
                SandboxCommand.shroot(paths, command, paths.shrootRuntimeDir())
            EngineChoice.PROOT -> SandboxCommand.proot(paths, command)
        }
        val builder = container.processBuilder
        environment.forEach { (k, v) -> builder.environment()[k] = v }
        val process = builder.start()
        onStarted(process)
        // Drain output on a daemon thread so the pipe never blocks the child.
        Thread {
            try {
                process.inputStream.bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                // Process was destroyed; nothing to drain.
            }
        }.apply { isDaemon = true; name = "sandbox-desktop-drain"; start() }
    }

    private suspend fun waitUntil(timeoutMs: Long, check: suspend () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (check()) return true
            delay(500)
        }
        return check()
    }

    fun stopDesktop() {
        listOf(xvfb, openbox).forEach { process ->
            process?.let {
                if (it.isAlive) it.destroy()
                if (it.isAlive && !it.waitFor(3, TimeUnit.SECONDS)) it.destroyForcibly()
            }
        }
        xvfb = null
        openbox = null
        desktopDetail = ""
    }

    /** Kills every tracked process (desktop children are the long-lived ones). */
    fun stopAll() = stopDesktop()
}
