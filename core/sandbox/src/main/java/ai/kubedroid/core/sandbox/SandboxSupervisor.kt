package ai.kubedroid.core.sandbox

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock

/**
 * Result of a container command: exit code plus captured combined output.
 * [tail] holds the last [OutputTail.LIMIT] non-empty lines exactly (the
 * [output] capture is capped head-first, so failure messages read the
 * tail, never the wrong end of a long log).
 */
data class ContainerResult(val exitCode: Long, val output: String, val tail: String = "") {
    val succeeded: Boolean get() = exitCode == 0L

    /** Best diagnostic text: exact tail, falling back to the raw capture. */
    fun diagnostics(): String = tail.ifBlank { OutputTail.render(output) }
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
        extraEnv: Map<String, String> = emptyMap(),
    ): ContainerResult = withContext(Dispatchers.IO) {
        while (true) {
            // M6: once the single guest session is up, every operation
            // multiplexes over it — a second engine exec would collide on
            // the store lease (device: "Device or resource busy", errno=16).
            val session = GuestSession.activeFor(engine)
            if (session != null) {
                return@withContext session.exec(shellJoin(command), timeoutMs, onLine, extraEnv)
            }
            val direct = GuestLease.mutex.withLock {
                // Re-check inside the lease: the session may have started
                // while we were waiting — never race its handshake.
                if (GuestSession.activeFor(engine) != null) {
                    null
                } else {
                    directRun(engine, command, timeoutMs, onLine, extraEnv)
                }
            }
            if (direct != null) return@withContext direct
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    /** Pre-session direct exec; always called under [GuestLease.mutex]. */
    private suspend fun directRun(
        engine: EngineChoice,
        command: List<String>,
        timeoutMs: Long,
        onLine: ((String) -> Unit)?,
        extraEnv: Map<String, String>,
    ): ContainerResult {
        val container = SandboxCommand.inEngine(paths, engine, command, extraEnv)
        // M4.5: merge stderr — npm/apt failures write their diagnostics to
        // stderr only, and an unread stderr pipe is also a latent deadlock.
        val process = container.processBuilder.redirectErrorStream(true).start()
        val output = StringBuilder()
        val tail = OutputTail.Ring()
        try {
            process.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (onLine != null) onLine(line)
                    tail.offer(line)
                    if (output.length < MAX_CAPTURE) output.appendLine(line)
                }
            }
            val finished = if (timeoutMs > 0) {
                process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            } else {
                process.waitFor()
                true
            }
            if (!finished) {
                process.destroyForcibly()
                throw IOException(
                    "container command timed out after ${timeoutMs}ms: " +
                        "${command.joinToString(" ").take(200)}",
                )
            }
            return ContainerResult(process.exitValue().toLong(), output.toString().trim(), tail.render())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    /** POSIX-quotes an argv back into one `sh -c` string for the session. */
    private fun shellJoin(command: List<String>): String = command.joinToString(" ") { arg ->
        if (arg.isNotEmpty() && arg.all { it.isLetterOrDigit() || it in "/._-:=+@," }) {
            arg
        } else {
            "'" + arg.replace("'", "'\\''") + "'"
        }
    }

    /** Runs `sh -c <script>` inside the container with live line streaming. */
    suspend fun sh(
        engine: EngineChoice,
        script: String,
        timeoutMs: Long,
        onLine: ((String) -> Unit)? = null,
        extraEnv: Map<String, String> = emptyMap(),
    ): ContainerResult = run(engine, listOf("sh", "-c", script), timeoutMs, onLine, extraEnv)

    /**
     * Streams [input] into the command's stdin while draining merged
     * output — how host-side downloads (Node tarball, agent binaries)
     * reach the container without any host-path bind: the artifact bytes
     * pipe straight into `tar -x`/`cat` in-process. Stdin closes when the
     * copy finishes, so readers see a clean EOF.
     */
    suspend fun feedFile(
        engine: EngineChoice,
        command: List<String>,
        input: File,
        timeoutMs: Long,
        onLine: ((String) -> Unit)? = null,
    ): ContainerResult = withContext(Dispatchers.IO) {
        // Bootstrap-only path (archive pipes): the session starts at the
        // Desktop stage, after every feedFile stage, so this never races a
        // live lease — guard loudly if that invariant ever breaks.
        check(GuestSession.activeFor(engine) == null) {
            "feedFile cannot run while the guest session is active (M6 single-session rule)"
        }
        GuestLease.mutex.withLock { directFeed(engine, command, input, timeoutMs, onLine) }
    }

    private suspend fun directFeed(
        engine: EngineChoice,
        command: List<String>,
        input: File,
        timeoutMs: Long,
        onLine: ((String) -> Unit)?,
    ): ContainerResult {
        val container = SandboxCommand.inEngine(paths, engine, command)
        val process = container.processBuilder.redirectErrorStream(true).start()
        val output = StringBuilder()
        val tail = OutputTail.Ring()
        val feeder = Thread {
            try {
                input.inputStream().use { source ->
                    process.outputStream.use { sink -> source.copyTo(sink) }
                }
            } catch (_: IOException) {
                // The command exited before consuming everything — its exit
                // code (and captured output) decide the outcome.
            }
        }.apply {
            isDaemon = true
            name = "sandbox-feed"
            start()
        }
        try {
            process.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (onLine != null) onLine(line)
                    tail.offer(line)
                    if (output.length < MAX_CAPTURE) output.appendLine(line)
                }
            }
            val finished = if (timeoutMs > 0) {
                process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            } else {
                process.waitFor()
                true
            }
            if (!finished) {
                process.destroyForcibly()
                throw IOException(
                    "feed timed out after ${timeoutMs}ms: " +
                        "${command.joinToString(" ").take(200)}",
                )
            }
            feeder.join(2_000)
            return ContainerResult(process.exitValue().toLong(), output.toString().trim(), tail.render())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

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

    companion object {
        /**
         * Fast landscape desktop (M6 device request): Live Spectator and
         * `linux_gui_*` frames are read back at this size — 1280x720
         * portrait wasted bandwidth for a phone-held preview.
         */
        const val DESKTOP_GEOMETRY = "1280x720x24"
    }

    @Volatile
    private var xvfb: Process? = null

    @Volatile
    private var openbox: Process? = null

    /** Tail of the last spawned desktop process output (never discarded). */
    @Volatile
    private var lastSpawnOutput: String = ""

    @Volatile
    var desktopDetail: String = ""
        private set

    private val _desktopStatus = MutableStateFlow<String?>(null)

    /**
     * Live desktop-start progress (report bug 1): apt install lines
     * like "Installing Linux desktop packages (tint2, pcmanfm,
     * lxterminal)..." stream here and the LivePreviewSheet banner
     * shows them while Start Desktop runs.
     */
    val desktopStatus: StateFlow<String?> = _desktopStatus.asStateFlow()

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
            listOf("Xvfb", ":1", "-screen", "0", DESKTOP_GEOMETRY, "-nolisten", "tcp"),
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
        _desktopStatus.value = "Starting Linux desktop (openbox, tint2, pcmanfm)..."
        // Device report item 3 + report bug 1: a REAL desktop session
        // (dbus + openbox + tint2 + pcmanfm --desktop + lxterminal +
        // feh). One tracked shell process — the field stays `openbox`
        // so spawn-name tracking and desktopAlive are unchanged. The
        // pre-launch package gate streams its progress lines into the
        // sheet status flow (never discarded; apt's own output appends
        // to /tmp/kubedroid-desktop.log).
        val apt = runner.sh(
            engine,
            DesktopSession.aptScript(),
            5 * 60_000,
            onLine = { line -> _desktopStatus.value = line },
        )
        if (!apt.succeeded) {
            // Report bug 1: an apt failure must surface HERE — never
            // silently spawn a desktop that is missing its packages.
            // diagnostics() carries the tail (apt's own error lines +
            // the script's FAILED marker).
            val aptTail = apt.diagnostics()
            stopDesktop()
            throw IOException(
                buildString {
                    append("desktop package install failed — see ${DesktopSession.LOG}")
                    if (aptTail.isNotBlank()) {
                        append("\n")
                        append(aptTail)
                    }
                },
            )
        }
        // Report bug 1: a real left_ptr cursor BEFORE the session
        // spawns (never Xvfb `-nocursor`; the X server is already up
        // because the socket check passed).
        runner.sh(
            engine,
            "command -v xsetroot >/dev/null 2>&1 && " +
                "DISPLAY=:1 xsetroot -cursor_name left_ptr || true",
            10_000,
        )
        spawn(
            engine,
            DesktopSession.command(),
            environment = mapOf("DISPLAY" to ":1"),
            onStarted = { openbox = it },
        )
        val sessionUp = waitUntil(timeoutMs = 30_000) {
            openbox?.isAlive == true && runner.sh(
                engine,
                "DISPLAY=:1 xdotool getdisplaygeometry >/dev/null 2>&1",
                5_000,
            ).succeeded
        }
        if (!sessionUp) {
            // Report bug 1: an honest footer — the last lines of the
            // session log (daemon stderr included) travel with the
            // failure instead of a generic "did not come up".
            val tail = runner.sh(
                engine,
                "tail -n 3 ${DesktopSession.LOG} 2>/dev/null || true",
                5_000,
            ).output.trim()
            val spawnTail = lastSpawnOutput.trim()
            stopDesktop()
            throw IOException(
                buildString {
                    append("desktop session (openbox/tint2/pcmanfm) failed to come up on DISPLAY=:1")
                    if (tail.isNotBlank()) {
                        append("\nlast lines of ${DesktopSession.LOG}:\n")
                        append(tail)
                    }
                    if (spawnTail.isNotBlank()) {
                        append("\nprocess output:\n")
                        append(spawnTail.takeLast(600))
                    }
                },
            )
        }
        // Device (01:14): the idle desktop rendered pure black because
        // xsetroot was missing from the minimal rootfs. Guarantee a
        // visible, subtly-textured backdrop: install x11-xserver-utils
        // on demand (toolset already populated the apt lists), tile a
        // tiny dot-grid XBM over #14161B so "Xvfb alive" is obvious at
        // a glance, and fall back to the solid color if the install
        // failed (offline) — never silently black.
        runner.sh(
            engine,
            "command -v xsetroot >/dev/null 2>&1 || " +
                "apt-get install -y -qq x11-xserver-utils >/dev/null 2>&1 || true",
            60_000,
        )
        runner.sh(
            engine,
            "command -v xsetroot >/dev/null 2>&1 || exit 0; " +
                "printf '%s\\n' " +
                "'#define kd_grid_width 8' '#define kd_grid_height 8' " +
                "'static char kd_grid_bits[] = { 0x01,0x00,0x00,0x00,0x00,0x00,0x00,0x00 };' " +
                "> /root/.kd_grid.xbm; " +
                "DISPLAY=:1 xsetroot -bitmap /root/.kd_grid.xbm " +
                "-fg '#1E2430' -bg '#14161B' 2>/dev/null || " +
                "DISPLAY=:1 xsetroot -solid '#14161B' 2>/dev/null || true",
            10_000,
        )
        desktopDetail = "Xvfb :1 $DESKTOP_GEOMETRY + desktop session " +
            "(openbox/tint2/pcmanfm/feh, pid ${xvfb?.pid() ?: "?"} / ${openbox?.pid() ?: "?"})"
    }

    private suspend fun spawn(
        engine: EngineChoice,
        command: List<String>,
        environment: Map<String, String> = emptyMap(),
        onStarted: (Process) -> Unit,
    ) {
        // M6: when the single guest session is live the desktop children
        // are ITS children — never a second engine exec (errno=16 lease).
        val session = GuestSession.activeFor(engine)
        val process = if (session != null) {
            val name = if (command.firstOrNull() == "Xvfb") "xvfb" else "openbox"
            session.spawnProcess(name, command, environment)
        } else {
            val container = when (engine) {
                EngineChoice.SHROOT ->
                    SandboxCommand.shroot(paths, command, paths.shrootRuntimeDir())
                EngineChoice.PROOT -> SandboxCommand.proot(paths, command)
            }
            val builder = container.processBuilder
            environment.forEach { (k, v) -> builder.environment()[k] = v }
            builder.start()
        }
        onStarted(process)
        // Drain output on a daemon thread so the pipe never blocks the
        // child — and KEEP the tail (report bug 1: never discard
        // stderr; the failure message appends it).
        Thread {
            try {
                val text = process.inputStream.bufferedReader().use { it.readText() }
                if (text.isNotBlank()) lastSpawnOutput = text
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
        _desktopStatus.value = null
        lastSpawnOutput = ""
    }

    /** Kills every tracked process (desktop children are the long-lived ones). */
    fun stopAll() = stopDesktop()
}
