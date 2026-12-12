package ai.kubedroid.core.sandbox

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Host-side client for the ONE persistent in-guest session (M6 device
 * bug: `shroot: … Device or resource busy (errno=16)` when Xvfb, serve,
 * claude, Inspector probes and the raw shell each opened their own engine
 * exec against the same leased store).
 *
 * [start] spawns exactly one `shroot exec` (or `proot`) running the
 * embedded [SessionDaemon] and keeps its stdin/stdout as the protocol
 * channel; every later guest operation multiplexes over that channel.
 * [GuestLease.mutex] serializes session handshake against the direct
 * (pre-session) exec path so a second engine process can never race the
 * lease.
 */
class GuestSession private constructor(
    private val process: Process,
    val engine: EngineChoice,
    /** Host-visible store root captured during the handshake (SHroot `path`). */
    val storeRoot: String?,
) {
    private val writer = process.outputStream.bufferedWriter(Charsets.UTF_8)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<SessionCodec.Reply>>()
    private val lineCallbacks = ConcurrentHashMap<Long, (String) -> Unit>()
    private val children = ConcurrentHashMap<String, SessionChild>()
    private val nextId = AtomicLong(1)
    private val writeLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var isAlive: Boolean = true
        private set

    private val stderrTail = StringBuilder()

    // ------------------------------------------------------------ lifecycle

    private fun startReader() {
        Thread {
            try {
                process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        dispatch(line)
                    }
                }
            } catch (_: IOException) {
                // Stream closed — handled by onSessionDeath below.
            }
            onSessionDeath("guest session ended")
        }.apply {
            isDaemon = true
            name = "guest-session-reader"
            start()
        }
        Thread {
            try {
                process.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        synchronized(stderrTail) {
                            if (stderrTail.length < 4_000) stderrTail.appendLine(line)
                        }
                    }
                }
            } catch (_: IOException) {
                // Stream closed with the process.
            }
        }.apply {
            isDaemon = true
            name = "guest-session-stderr"
            start()
        }
    }

    private fun dispatch(line: String) {
        when (val msg = SessionCodec.parse(line)) {
            is SessionCodec.Reply -> pending[msg.id]?.complete(msg)
            is SessionCodec.Event -> when (msg.kind) {
                "line" -> msg.key.toLongOrNull()?.let { id -> lineCallbacks[id]?.invoke(msg.data) }
                "out", "err" -> children[msg.key]?.offer(msg.kind, msg.data)
                "exit" -> children[msg.key]?.exited(msg.data.toIntOrNull() ?: -1)
            }
            else -> // Unknown line — never on the protocol channel; ignore.
                Unit
        }
    }

    private fun onSessionDeath(reason: String) {
        if (!isAlive) return
        isAlive = false
        if (active === this) active = null
        val error = IOException(reason)
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
        lineCallbacks.clear()
        children.values.forEach { child -> child.exited(-1) }
        children.clear()
    }

    // -------------------------------------------------------------- requests

    private suspend fun request(
        id: Long,
        op: String,
        args: List<String>,
        waitMs: Long?,
    ): SessionCodec.Reply {
        val deferred = CompletableDeferred<SessionCodec.Reply>()
        pending[id] = deferred
        try {
            synchronized(writeLock) {
                writer.write(SessionCodec.request(id, op, args))
                writer.write("\n")
                writer.flush()
            }
            val reply = if (waitMs != null && waitMs > 0) {
                withTimeoutOrNull(waitMs) { deferred.await() }
            } else {
                deferred.await()
            }
            return reply ?: throw IOException(
                "guest session $op timed out after ${waitMs}ms" + stderrText(),
            )
        } finally {
            pending.remove(id)
        }
    }

    private fun stderrText(): String = synchronized(stderrTail) {
        if (stderrTail.isBlank()) "" else "\nstderr: ${stderrTail.toString().trim().take(400)}"
    }

    private fun newId(): Long = nextId.getAndIncrement()

    // ------------------------------------------------------------------ exec

    /**
     * One-shot `sh -c` inside the session with live line streaming —
     * the same contract as [ContainerRunner]'s direct path (head-capped
     * output + exact non-empty tail), minus the second engine process.
     */
    suspend fun exec(
        script: String,
        timeoutMs: Long,
        onLine: ((String) -> Unit)? = null,
        extraEnv: Map<String, String> = emptyMap(),
    ): ContainerResult = withContext(Dispatchers.IO) {
        val id = newId()
        val output = StringBuilder()
        val ring = OutputTail.Ring()
        // Reader thread appends while this coroutine reads the result —
        // one lock keeps StringBuilder and the tail ring single-threaded.
        val lock = Any()
        lineCallbacks[id] = { line ->
            synchronized(lock) {
                onLine?.invoke(line)
                ring.offer(line)
                if (output.length < SessionCodec.MAX_PAYLOAD) output.appendLine(line)
            }
        }
        try {
            val args = buildList {
                add(SessionCodec.b64(script))
                add(timeoutMs.toString())
                add(extraEnv.size.toString())
                extraEnv.forEach { (key, value) ->
                    add(SessionCodec.b64(key))
                    add(SessionCodec.b64(value))
                }
            }
            val waitMs = if (timeoutMs > 0) timeoutMs + 5_000 else null
            val reply = request(id, SessionCodec.OP_EXEC, args, waitMs)
            if (reply.code == -9) {
                throw IOException("guest exec timed out after ${timeoutMs}ms${stderrText()}")
            }
            synchronized(lock) {
                if (output.isEmpty() && reply.payload.isNotEmpty()) {
                    // Events are the primary stream; the payload is the
                    // fallback when line events were dropped (never both).
                    reply.payload.lineSequence().forEach { line ->
                        onLine?.invoke(line)
                        ring.offer(line)
                        if (output.length < SessionCodec.MAX_PAYLOAD) output.appendLine(line)
                    }
                }
                ContainerResult(reply.code.toLong(), output.toString().trim(), ring.render())
            }
        } finally {
            lineCallbacks.remove(id)
        }
    }

    // -------------------------------------------------------- named children

    /**
     * Starts a named long-lived guest child (Xvfb, openbox, opencode
     * serve, claude turn, raw shell) inside the session and returns a
     * [Process] view over its streams so existing adapters keep working.
     */
    suspend fun spawnProcess(
        name: String,
        argv: List<String>,
        env: Map<String, String> = emptyMap(),
    ): Process = withContext(Dispatchers.IO) {
        // Register before the request: the daemon replies before it starts
        // pumping events, but the reader thread may observe an exit event
        // before this coroutine resumes.
        val child = SessionChild(name, -1)
        children[name] = child
        val id = newId()
        try {
            val args = buildList {
                add(SessionCodec.b64(name))
                add(argv.size.toString())
                argv.forEach { add(SessionCodec.b64(it)) }
                add(env.size.toString())
                env.forEach { (key, value) ->
                    add(SessionCodec.b64(key))
                    add(SessionCodec.b64(value))
                }
            }
            val reply = request(id, SessionCodec.OP_SPAWN, args, 20_000)
            if (reply.code != 0) {
                children.remove(name)
                throw IOException("spawn $name failed: ${reply.payload}${stderrText()}")
            }
            child.pid = reply.payload.toLongOrNull() ?: -1L
            SessionProcess(this@GuestSession, child)
        } catch (failure: Throwable) {
            children.remove(name)
            throw failure
        }
    }

    suspend fun killChild(name: String) {
        val id = newId()
        runCatching {
            request(id, SessionCodec.OP_KILL, listOf(SessionCodec.b64(name)), 10_000)
        }
        children.remove(name)?.exited(-1)
    }

    suspend fun writeTo(name: String, data: ByteArray) {
        val id = newId()
        request(
            id,
            SessionCodec.OP_WRITE,
            listOf(SessionCodec.b64(name), SessionCodec.b64(data)),
            10_000,
        )
    }

    suspend fun closeChildStdin(name: String) {
        val id = newId()
        runCatching {
            request(id, SessionCodec.OP_CLOSE_STDIN, listOf(SessionCodec.b64(name)), 5_000)
        }
    }

    internal fun forgetChild(name: String) {
        children.remove(name)
    }

    internal fun destroyChild(name: String) {
        scope.launch { runCatching { killChild(name) } }
    }

    // -------------------------------------------------------------- shutdown

    /** Best-effort teardown; never suspends (called from stop paths). */
    fun shutdown() {
        if (!isAlive) return
        try {
            synchronized(writeLock) {
                writer.write(SessionCodec.request(newId(), SessionCodec.OP_SHUTDOWN, emptyList()))
                writer.write("\n")
                writer.flush()
            }
        } catch (_: IOException) {
            // Already gone.
        }
        Thread {
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {
                return@Thread
            }
            if (process.isAlive) process.destroyForcibly()
        }.apply { isDaemon = true; name = "guest-session-reaper"; start() }
        onSessionDeath("guest session stopped")
    }

    companion object {
        @Volatile
        var active: GuestSession? = null
            private set

        /** Active session for [engine] while its process is alive. */
        fun activeFor(engine: EngineChoice): GuestSession? =
            active?.takeIf { it.isAlive && it.engine == engine }

        /**
         * Idempotent start under the host-side lease: at most one session
         * ever exists, and no direct exec can overlap the handshake.
         */
        suspend fun start(paths: SandboxPaths, engine: EngineChoice): GuestSession =
            withContext(Dispatchers.IO) {
                GuestLease.mutex.withLock {
                    active?.let { existing ->
                        if (existing.engine == engine && existing.isAlive) {
                            return@withLock existing
                        }
                        existing.shutdown()
                    }
                    val storeRoot = captureStoreRoot(paths, engine)
                    val scriptBytes = SessionDaemon.SOURCE.toByteArray(Charsets.UTF_8)
                    val bootstrap = buildString {
                        append("mkdir -p /root/.sandbox-shared && ")
                        append("head -c ${scriptBytes.size} > ${SessionDaemon.GUEST_PATH} && ")
                        append("exec python3 -u ${SessionDaemon.GUEST_PATH}")
                    }
                    val container = SandboxCommand.inEngine(paths, engine, listOf("sh", "-c", bootstrap))
                    val process = container.processBuilder.start()
                    try {
                        process.outputStream.write(scriptBytes)
                        process.outputStream.flush()
                    } catch (failure: IOException) {
                        process.destroyForcibly()
                        throw IOException(
                            "guest session handshake failed: ${failure.message}${stderrOf(process)}",
                        )
                    }
                    val session = GuestSession(process, engine, storeRoot)
                    active = session
                    session.startReader()
                    val id = session.newId()
                    val pong = runCatching {
                        session.request(id, SessionCodec.OP_PING, emptyList(), 15_000)
                    }.getOrNull()
                    if (pong == null || pong.code != 0) {
                        session.shutdown()
                        throw IOException(
                            "guest session did not answer ping" + stderrOf(process),
                        )
                    }
                    session
                }
            }

        /** Non-suspend teardown for stop/reset paths. */
        fun stopActive() {
            active?.shutdown()
        }

        /**
         * Adapter spawn bridge: route a wrapped engine command through the
         * live session (its pure guest argv), or null when there is no
         * session — the caller falls back to a direct spawn (bootstrap).
         */
        fun spawnFor(command: ContainerCommand): Process? {
            val session = active ?: return null
            val guest = command.guestCommand ?: return null
            if (!session.isAlive) return null
            val name = "child-" + SPAWN_SEQ.incrementAndGet()
            return kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                session.spawnProcess(name, guest, command.environment)
            }
        }

        private val SPAWN_SEQ = AtomicLong(1)

        /** Host-visible store root for guest-file readback (SHroot only). */
        private fun captureStoreRoot(paths: SandboxPaths, engine: EngineChoice): String? =
            when (engine) {
                EngineChoice.PROOT -> paths.rootfs.absolutePath
                EngineChoice.SHROOT -> runCatching {
                    val command = SandboxCommand.shrootPath(paths)
                    val process = command.processBuilder
                        .redirectErrorStream(true)
                        .start()
                    // `shroot path` prints one short line — wait first (with
                    // a bound) so a hung CLI can never stall the handshake.
                    if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                        process.destroyForcibly()
                        return@runCatching null
                    }
                    if (process.exitValue() != 0) return@runCatching null
                    process.inputStream.bufferedReader().readText()
                        .trim()
                        .takeIf { it.isNotEmpty() }
                }.getOrNull()
            }

        private fun stderrOf(process: Process): String = try {
            // Non-blocking: a hung handshake must never stall the caller.
            val available = process.errorStream.available()
            if (available <= 0) {
                ""
            } else {
                val bytes = ByteArray(minOf(available, 2_048))
                val read = process.errorStream.read(bytes)
                if (read > 0) "\nstderr: ${String(bytes, 0, read).trim()}" else ""
            }
        } catch (_: IOException) {
            ""
        }
    }
}

/**
 * Host-side lease for DIRECT engine execs (bootstrap and anything before
 * the session exists). Serializes direct-vs-direct and direct-vs-session
 * transitions — a second engine process can never collide with a live
 * lease (device: `errno=16`).
 */
object GuestLease {
    val mutex = kotlinx.coroutines.sync.Mutex()
}

/** One named child of the session: queued line pumps + exit signal. */
internal class SessionChild(val name: String, pid: Long) {
    @Volatile
    var pid: Long = pid

    private val outQueue = LinkedBlockingQueue<String?>(2_000)
    private val errQueue = LinkedBlockingQueue<String?>(2_000)
    private val outPipe = PipedOutputStream()
    private val errPipe = PipedOutputStream()
    val outStream: InputStream = PipedInputStream(outPipe, 64 * 1024)
    val errStream: InputStream = PipedInputStream(errPipe, 64 * 1024)
    val exit = CompletableDeferred<Int>()
    init {
        pump(outQueue, outPipe, "session-$name-out")
        pump(errQueue, errPipe, "session-$name-err")
    }

    fun offer(kind: String, line: String) {
        val queue = if (kind == "out") outQueue else errQueue
        if (!queue.offer(line)) {
            queue.poll()
            queue.offer(line)
        }
    }

    fun exited(code: Int) {
        if (exit.complete(code)) {
            poison(outQueue)
            poison(errQueue)
        }
    }

    private fun poison(queue: LinkedBlockingQueue<String?>) {
        if (!queue.offer(null)) {
            queue.poll()
            queue.offer(null)
        }
    }

    private fun pump(queue: LinkedBlockingQueue<String?>, pipe: PipedOutputStream, threadName: String) {
        Thread {
            try {
                while (true) {
                    val line = queue.take() ?: break
                    pipe.write((line + "\n").toByteArray(Charsets.UTF_8))
                    pipe.flush()
                }
            } catch (_: IOException) {
                // Consumer went away.
            } catch (_: InterruptedException) {
                // Session teardown.
            } finally {
                try {
                    pipe.close()
                } catch (_: IOException) {
                    // Already closed.
                }
            }
        }.apply {
            isDaemon = true
            name = threadName
            start()
        }
    }
}

/**
 * [Process] view of a session child: stdin rides `write` requests, stdout
 * and stderr are the child's line pumps, lifecycle follows the daemon's
 * `exit` event. Existing adapters (claude NDJSON turns, opencode serve,
 * desktop children, raw shell) use it unchanged.
 */
internal class SessionProcess(
    private val session: GuestSession,
    private val child: SessionChild,
) : Process() {

    private val stdinBuffer = ByteArrayOutputStream()

    override fun getOutputStream(): OutputStream = object : OutputStream() {
        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            val chunk = b.copyOfRange(off, off + len)
            synchronized(stdinBuffer) { stdinBuffer.write(chunk) }
            // Protocol lines must be complete frames; callers flush at
            // message boundaries (NDJSON lines, shell commands), so flush
            // eagerly per write.
            flushStdin()
        }

        override fun flush() = flushStdin()

        override fun close() {
            flushStdin()
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                runCatching { session.closeChildStdin(child.name) }
            }
        }
    }

    private fun flushStdin() {
        val bytes = synchronized(stdinBuffer) {
            if (stdinBuffer.size() == 0) return
            val out = stdinBuffer.toByteArray()
            stdinBuffer.reset()
            out
        }
        kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            runCatching { session.writeTo(child.name, bytes) }
        }
    }

    override fun getInputStream(): InputStream = child.outStream

    override fun getErrorStream(): InputStream = child.errStream

    override fun waitFor(): Int = kotlinx.coroutines.runBlocking {
        child.exit.await()
    }

    override fun waitFor(timeout: Long, unit: java.util.concurrent.TimeUnit): Boolean =
        kotlinx.coroutines.runBlocking {
            withTimeoutOrNull(unit.toMillis(timeout)) { child.exit.await() } != null
        }

    override fun exitValue(): Int {
        if (!child.exit.isCompleted) throw IllegalStateException("guest child not terminated")
        return child.exit.getCompleted()
    }

    override fun isAlive(): Boolean = !child.exit.isCompleted

    override fun pid(): Long = child.pid

    override fun destroy() {
        session.destroyChild(child.name)
    }

    override fun destroyForcibly(): Process {
        destroy()
        return this
    }

    override fun onExit(): java.util.concurrent.CompletableFuture<Process> {
        val future = java.util.concurrent.CompletableFuture<Process>()
        Thread {
            future.complete(this)
        }.apply { isDaemon = true; start() }
        return future
    }
}
