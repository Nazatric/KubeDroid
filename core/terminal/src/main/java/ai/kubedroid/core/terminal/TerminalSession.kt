package ai.kubedroid.core.terminal

import com.johnan.terminal.core.TerminalEmulator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * One live PTY attached to a VT emulator.
 *
 * The reader thread pumps [PtyBackend.read] into
 * [TerminalEmulator.processOutputSync]; EOF reaps the child through
 * [PtyBackend.waitFor] and publishes the exit code. All policy (what to
 * spawn, notifications, tab UI) stays with the caller — this class only
 * owns the byte pump and lifecycle.
 */
class TerminalSession(
    val id: String,
    val label: String,
    private val backend: PtyBackend,
    val emulator: TerminalEmulator = TerminalEmulator(),
) {

    private val _exitCode = MutableStateFlow<Int?>(null)
    val exitCode: StateFlow<Int?> = _exitCode.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    @Volatile
    private var masterFd: Int = -1

    @Volatile
    private var pid: Int = -1

    @Volatile
    private var closed: Boolean = false

    @Volatile
    private var lastOutputNanos: Long = System.nanoTime()

    private var readerScope: CoroutineScope? = null

    /**
     * Milliseconds since the guest last produced output — the "Agent
     * waiting for input" idle heuristic behind the notification.
     */
    fun idleMs(): Long = (System.nanoTime() - lastOutputNanos) / 1_000_000

    /**
     * Spawns [argv] on a fresh PTY sized [rows] x [cols] and starts the
     * reader pump. The emulator is resized to match before any output
     * arrives so the guest never sees a stale grid.
     */
    suspend fun start(
        argv: List<String>,
        cwd: String?,
        env: Map<String, String>,
        rows: Int,
        cols: Int,
    ) {
        check(!_isRunning.value) { "session $id already started" }
        closed = false
        _exitCode.value = null
        val process = backend.spawn(
            argv.toTypedArray(),
            cwd,
            env.map { (k, v) -> "$k=$v" }.toTypedArray(),
            rows,
            cols,
        )
        masterFd = process.masterFd
        pid = process.pid
        emulator.resizeSync(rows, cols)
        lastOutputNanos = System.nanoTime()
        _isRunning.value = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        readerScope = scope
        scope.launch { readLoop() }
    }

    private suspend fun CoroutineScope.readLoop() {
        val buffer = ByteArray(PTY_CHUNK_BYTES)
        while (isActive && !closed) {
            val fd = masterFd
            if (fd < 0) break
            val n = runCatching { backend.read(fd, buffer) }.getOrDefault(-1)
            when {
                n > 0 -> {
                    lastOutputNanos = System.nanoTime()
                    runCatching { emulator.processOutputSync(buffer, n) }
                }
                n == 0 -> continue // poll timeout — keep pumping
                else -> break // EOF or backend error: reap below
            }
        }
        val status = runCatching { backend.waitFor(pid) }.getOrDefault(-1)
        _exitCode.value = status
        _isRunning.value = false
    }

    /** URL under a tapped cell — OSC 8 hyperlink or printed text. */
    fun urlAt(row: Int, col: Int): String? = emulator.urlAt(row, col)

    /** Newest auth-looking URL on the visible screen, or null. */
    fun authUrlInScreen(): String? = emulator.authUrlInScreen()

    /**
     * Emits the newest on-screen auth URL on every screen change — the
     * workspace collects plain `String?`s (never kmp types).
     */
    fun authUrlUpdates(): Flow<String?> =
        emulator.screenState.map { authUrlInScreen() }.distinctUntilChanged()

    /** Current DECCKM state — the keys-row arrow encoding. */
    fun applicationCursorKeys(): Boolean = emulator.applicationCursorKeysEnabled

    /** Bracketed-paste wrapping when the TUI has ?2004h enabled. */
    fun formatPaste(text: String): String = emulator.formatPaste(text)

    /**
     * Plain-text rendering of scrollback + visible rows for the copy
     * sheet — keeps the kmp cell types inside this module.
     */
    fun transcript(): String {
        val state = emulator.snapshotScreenState()
        fun appendRow(row: Array<com.johnan.terminal.core.TerminalCell>, into: StringBuilder) {
            row.joinTo(into, separator = "") { cell ->
                if (cell.isWideSpacer) "" else cell.glyphString()
            }
            into.append('\n')
        }
        return buildString {
            state.scrollback.forEach { appendRow(it, this) }
            state.rows.forEach { appendRow(it, this) }
        }.trimEnd()
    }

    /** Sends UTF-8 [text] to the PTY master, looping on short writes. */
    suspend fun writeText(text: String) = write(text.toByteArray(Charsets.UTF_8))

    /** Sends raw [bytes] to the PTY master, looping on short writes. */
    suspend fun write(bytes: ByteArray) {
        val fd = masterFd
        if (fd < 0) return
        var offset = 0
        while (offset < bytes.size && !closed) {
            val n = runCatching { backend.write(fd, bytes, offset, bytes.size - offset) }
                .getOrDefault(-1)
            if (n <= 0) return
            offset += n
        }
    }

    /**
     * Propagates a new grid to both the kernel (TIOCSWINSZ → SIGWINCH in
     * the guest) and the emulator (cell reflow); returns whether both
     * accepted the size.
     */
    suspend fun resize(rows: Int, cols: Int): Boolean {
        if (masterFd < 0) return false
        val kernelOk = runCatching { backend.resize(masterFd, rows, cols) }.getOrDefault(false)
        val emulatorOk = runCatching { emulator.resizeSync(rows, cols) }.getOrDefault(false)
        return kernelOk && emulatorOk
    }

    /** SIGHUP to the child; the reader loop reaps the exit code. */
    suspend fun hangup() {
        if (pid > 0) runCatching { backend.signal(pid, SIGHUP) }
    }

    /** Hard kill (SIGKILL) — last resort for a wedged guest. */
    suspend fun kill() {
        if (pid > 0) runCatching { backend.signal(pid, SIGKILL) }
    }

    /** Closes the master fd (child sees EOF on its tty) and stops pumping. */
    suspend fun close() {
        closed = true
        val fd = masterFd
        if (fd >= 0) {
            masterFd = -1
            runCatching { backend.close(fd) }
        }
    }

    companion object {
        const val PTY_CHUNK_BYTES = 8192
        const val SIGHUP = 1
        const val SIGKILL = 9
    }
}
