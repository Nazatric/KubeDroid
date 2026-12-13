package ai.kubedroid.core.sandbox

import ai.kubedroid.core.terminal.PtyBackend
import ai.kubedroid.core.terminal.PtyException
import ai.kubedroid.core.terminal.PtyProcess
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-wide PTY handle allocator. Every [SessionPtyBackend] instance
 * shares it: each tab builds its own backend, and per-instance counters
 * all restarted at 1 — the second tab (or a tab re-created after
 * navigating to Settings) re-spawned `term-1` and the daemon refused it
 * with `pty already running: term-1` (device 01:57–02:34).
 */
internal object PtyNames {
    private val counter = AtomicInteger(1)

    /** Fresh unique handle for one PTY (`term-1`, `term-2`, …). */
    fun nextHandle(): Int = counter.getAndIncrement()
}

/**
 * [PtyBackend] over the ONE guest session's `pty_*` channel.
 *
 * The M6 lease forbids a second engine exec while the multiplexer owns the
 * store, so terminal tabs (OpenCode TUI, shells) attach PTYs *inside* that
 * session: `pty_spawn` → daemon `pty.fork()` → child gets a controlling
 * terminal on the slave (`isatty(0)==1`, TIOCSWINSZ, real job control).
 *
 * The "master fd" this backend hands to
 * [ai.kubedroid.core.terminal.TerminalSession] is a host-side handle (the
 * real fd lives in the daemon); reads are served from the channel's event
 * queue.
 */
class SessionPtyBackend(private val session: GuestSession) : PtyBackend {

    private val handles = ConcurrentHashMap<Int, String>()
    private val nameByPid = ConcurrentHashMap<Int, String>()

    private fun nameOf(masterFd: Int): String =
        handles[masterFd] ?: throw PtyException(9, "unknown pty handle $masterFd")

    override suspend fun spawn(
        argv: Array<String>,
        cwd: String?,
        envp: Array<String>,
        rows: Int,
        cols: Int,
    ): PtyProcess {
        val env = envp.mapNotNull { entry ->
            val idx = entry.indexOf('=')
            if (idx <= 0) null else entry.substring(0, idx) to entry.substring(idx + 1)
        }.toMap()
        val handle = PtyNames.nextHandle()
        val name = "term-$handle"
        val pid = session.ptySpawn(
            name = name,
            argv = argv.toList(),
            env = env,
            cwd = cwd ?: "",
            rows = rows,
            cols = cols,
        )
        handles[handle] = name
        nameByPid[pid.toInt()] = name
        return PtyProcess(pid = pid.toInt(), masterFd = handle)
    }

    override suspend fun resize(masterFd: Int, rows: Int, cols: Int): Boolean =
        runCatching {
            session.ptyResize(nameOf(masterFd), rows, cols)
            true
        }.getOrDefault(false)

    override suspend fun read(masterFd: Int, buffer: ByteArray): Int {
        val name = handles[masterFd] ?: return -1
        val chunk = session.ptyRead(name, READ_TIMEOUT_MS)
        if (chunk != null) {
            val n = minOf(chunk.size, buffer.size)
            chunk.copyInto(buffer, 0, 0, n)
            return n
        }
        // Timeout: EOF only once the child is reaped AND the queue drained.
        return if (session.ptyExitCode(name) != null) -1 else 0
    }

    override suspend fun write(masterFd: Int, buffer: ByteArray, offset: Int, count: Int): Int {
        if (count <= 0) return 0
        val slice = buffer.copyOfRange(offset, offset + count)
        session.ptyWrite(nameOf(masterFd), slice)
        return count
    }

    override suspend fun close(masterFd: Int) {
        val name = handles.remove(masterFd) ?: return
        nameByPid.values.remove(name)
        session.ptyClose(name)
    }

    override suspend fun waitFor(pid: Int): Int {
        // The reader only reaches waitFor after EOF; the exit event has
        // almost always landed — bounded wait covers the race.
        val name = nameByPid[pid] ?: return -1
        return session.ptyWaitFor(name, 5_000) ?: -1
    }

    override suspend fun signal(pid: Int, sig: Int) {
        val name = nameByPid[pid] ?: return
        session.ptySignal(name, sig)
    }

    companion object {
        const val READ_TIMEOUT_MS = 100L
    }
}
