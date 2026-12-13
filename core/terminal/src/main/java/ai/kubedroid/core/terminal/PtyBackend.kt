package ai.kubedroid.core.terminal

/** A spawned child attached to a PTY master. */
data class PtyProcess(val pid: Int, val masterFd: Int)

/** Spawn failure carrying a POSIX errno (positive). */
class PtyException(val errno: Int, message: String) : Exception(message)

/**
 * PTY operations required by [TerminalSession].
 *
 * Split so unit tests run against [FakePtyBackend] on the JVM while the app
 * uses either [AndroidPtyBackend] (direct `terminal_pty.c` spawn, pre-session)
 * or the sandbox session's PTY channel (post-session: the ONE engine exec is
 * the multiplexer, so tabs ride it instead of a second `shroot exec`).
 *
 * Methods are `suspend` because the session-backed implementation speaks a
 * request/reply protocol; implementations must be called from a background
 * dispatcher (the session reader already runs on IO).
 */
interface PtyBackend {
    /** Spawns `argv[0]` on a fresh PTY; throws [PtyException] on failure. */
    suspend fun spawn(
        argv: Array<String>,
        cwd: String?,
        envp: Array<String>,
        rows: Int,
        cols: Int,
    ): PtyProcess

    /** TIOCSWINSZ; `true` when the kernel accepted the new size. */
    suspend fun resize(masterFd: Int, rows: Int, cols: Int): Boolean

    /**
     * Reads available PTY output.
     * `> 0` bytes read, `0` on poll timeout, `-1` on EOF/error.
     */
    suspend fun read(masterFd: Int, buffer: ByteArray): Int

    /** Writes a slice; returns bytes accepted (caller loops on short writes). */
    suspend fun write(masterFd: Int, buffer: ByteArray, offset: Int, count: Int): Int

    /** Closes the master fd. */
    suspend fun close(masterFd: Int)

    /** Blocking reap; decoded exit status (>= 0 exit, < 0 signal/-errno). */
    suspend fun waitFor(pid: Int): Int

    /** Sends [sig] to the child process group. */
    suspend fun signal(pid: Int, sig: Int)
}

/** Production backend wrapping `terminal_pty.c`. */
class AndroidPtyBackend : PtyBackend {

    override suspend fun spawn(
        argv: Array<String>,
        cwd: String?,
        envp: Array<String>,
        rows: Int,
        cols: Int,
    ): PtyProcess {
        val result = TerminalPtyJni.createSubprocess(argv, cwd, envp, rows, cols)
        val first = result[0]
        if (first < 0 || result[1] < 0) {
            val errno = if (first < 0) -first else -result[1]
            throw PtyException(errno, "pty spawn failed (errno=$errno)")
        }
        return PtyProcess(pid = first, masterFd = result[1])
    }

    override suspend fun resize(masterFd: Int, rows: Int, cols: Int): Boolean =
        TerminalPtyJni.setWindowSize(masterFd, rows, cols) == 0

    override suspend fun read(masterFd: Int, buffer: ByteArray): Int =
        TerminalPtyJni.readMaster(masterFd, buffer)

    override suspend fun write(masterFd: Int, buffer: ByteArray, offset: Int, count: Int): Int =
        TerminalPtyJni.writeMaster(masterFd, buffer, offset, count)

    override suspend fun close(masterFd: Int) {
        TerminalPtyJni.closeFd(masterFd)
    }

    override suspend fun waitFor(pid: Int): Int = TerminalPtyJni.waitFor(pid)

    override suspend fun signal(pid: Int, sig: Int) {
        runCatching { android.system.Os.kill(pid, sig) }
    }
}
