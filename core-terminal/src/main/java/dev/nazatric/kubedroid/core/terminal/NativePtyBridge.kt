package dev.nazatric.kubedroid.core.terminal

/** Small JNI boundary for the local POSIX pseudo-terminal. */
class NativePtyBridge {
    external fun nativeSpawnPty(
        executable: String,
        argv: Array<String>,
        envp: Array<String>,
        workingDir: String,
        rows: Int,
        cols: Int,
        outPid: IntArray,
    ): Int

    external fun nativeResizePty(masterFd: Int, rows: Int, cols: Int): Int
    external fun nativeWaitForExit(pid: Int): Int
    external fun nativeSignalProcessGroup(pid: Int, signal: Int): Int
    external fun nativeCloseFd(fd: Int)

    companion object {
        init { System.loadLibrary("kubedroid_pty") }
    }
}
