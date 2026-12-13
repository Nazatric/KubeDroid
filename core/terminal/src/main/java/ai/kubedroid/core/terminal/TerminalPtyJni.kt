package ai.kubedroid.core.terminal

/**
 * JNI surface of `terminal_pty.c` (adapted from Horus, MIT — see NOTICE).
 *
 * Error contract mirrors the C helper: negative values are `-errno`
 * (except [waitFor], which returns a decoded exit status or
 * `-(1000 + errno)` so ECHILD can never look like a signal).
 */
object TerminalPtyJni {

    init {
        System.loadLibrary("kubedroid-pty")
    }

    /**
     * Spawns [argv][0] on a fresh PTY with a controlling terminal.
     * Returns `{pid, master_fd}` or `{-errno, -1}`.
     */
    external fun createSubprocess(
        argv: Array<String>,
        cwd: String?,
        envp: Array<String>,
        rows: Int,
        cols: Int,
    ): IntArray

    /** TIOCSWINSZ on the master; `0` or `-errno`. */
    external fun setWindowSize(masterFd: Int, rows: Int, cols: Int): Int

    /** Blocking waitpid; decoded exit status (see file header). */
    external fun waitFor(pid: Int): Int

    /** `close(fd)`; `0` or `-errno`. */
    external fun closeFd(fd: Int): Int

    /**
     * Polls the master up to 100 ms then reads.
     * Returns byte count (`>= 0`), `0` on timeout, `-1` on EOF, or `-errno`.
     */
    external fun readMaster(fd: Int, buffer: ByteArray): Int

    /** Writes a slice; returns bytes accepted or `-errno` (caller loops). */
    external fun writeMaster(fd: Int, buffer: ByteArray, offset: Int, count: Int): Int
}
