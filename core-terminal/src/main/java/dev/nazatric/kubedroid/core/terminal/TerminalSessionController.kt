package dev.nazatric.kubedroid.core.terminal

import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory
import org.connectbot.terminal.TerminalDimensions
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

sealed interface TerminalSessionState {
    data object IDLE : TerminalSessionState
    data object RUNNING : TerminalSessionState
    data class EXITED(val exitCode: Int) : TerminalSessionState
    data class ERROR(val message: String) : TerminalSessionState
}

/** Keeps a shell, emulator, scrollback, and serialized PTY I/O alive across tab changes. */
class TerminalSessionController(
    private var launchSpec: PtyLaunchSpec,
    private val clipboardCopy: (String) -> Unit = {},
    private val bridge: NativePtyBridge = NativePtyBridge(),
    private val initialColorScheme: TerminalColorScheme = TerminalColorSchemes.dark,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow<TerminalSessionState>(TerminalSessionState.IDLE)
    val state: StateFlow<TerminalSessionState> = mutableState.asStateFlow()
    private val mutableOAuthUrl = MutableStateFlow<String?>(null)
    val oauthUrl: StateFlow<String?> = mutableOAuthUrl.asStateFlow()

    fun dismissOAuthUrl() { mutableOAuthUrl.value = null }
    val modifiers = StickyModifierState()
    @Volatile var emulator: TerminalEmulator? = null
        private set
    @Volatile var autoShowKeyboard: Boolean = true
        private set
    @Volatile private var masterFd = -1
    @Volatile private var processId = -1
    private var descriptor: ParcelFileDescriptor? = null
    private var input: FileInputStream? = null
    private var output: FileOutputStream? = null
    private var readerJob: Job? = null
    private var writerJob: Job? = null
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var writes: Channel<ByteArray>? = null
    @Volatile private var closed = false
    private var oauthScanTail = ""

    @Synchronized
    private fun detectOAuth(bytes: ByteArray, count: Int) {
        val text = oauthScanTail + bytes.copyOfRange(0, count).toString(Charsets.UTF_8)
        val detected = OAuthUrlDetector.detect(text)
        if (detected != null) {
            mutableOAuthUrl.value = detected
            oauthScanTail = ""
        } else {
            oauthScanTail = text.takeLast(1_024)
        }
    }

    fun restartWith(spec: PtyLaunchSpec, autoShowKeyboard: Boolean = true) {
        if (closed) return
        this.autoShowKeyboard = autoShowKeyboard
        launchSpec = spec
        stopCurrentProcess()
        mutableState.value = TerminalSessionState.IDLE
        start()
    }

    fun start() {
        if (closed || mutableState.value == TerminalSessionState.RUNNING) return
        mutableState.value = TerminalSessionState.IDLE
        runCatching {
            val outPid = IntArray(1)
            val fd = bridge.nativeSpawnPty(
                executable = launchSpec.executable,
                argv = launchSpec.argumentVector(),
                envp = launchSpec.environmentVector(),
                workingDir = launchSpec.workingDir,
                rows = DEFAULT_ROWS,
                cols = DEFAULT_COLUMNS,
                outPid = outPid,
            )
            check(fd >= 0) { "Shell could not start" }
            masterFd = fd
            processId = outPid[0]
            descriptor = ParcelFileDescriptor.adoptFd(fd)
            input = FileInputStream(requireNotNull(descriptor).fileDescriptor)
            output = FileOutputStream(requireNotNull(descriptor).fileDescriptor)
            writes = Channel(Channel.UNLIMITED)
            val outgoing = requireNotNull(writes)
            writerJob = scope.launch(Dispatchers.IO) {
                for (bytes in outgoing) {
                    val stream = output ?: break
                    val writeResult = runCatching { stream.write(bytes); stream.flush() }
                    if (writeResult.isFailure) {
                        mutableState.value = TerminalSessionState.ERROR("Shell stopped unexpectedly")
                        outgoing.close(writeResult.exceptionOrNull())
                        break
                    }
                }
            }
            emulator = TerminalEmulatorFactory.create(
                looper = Looper.getMainLooper(),
                initialRows = DEFAULT_ROWS,
                initialCols = DEFAULT_COLUMNS,
                defaultForeground = Color(initialColorScheme.foreground),
                defaultBackground = Color(initialColorScheme.background),
                onKeyboardInput = { bytes -> writes?.trySend(bytes.copyOf()) },
                onResize = { dimensions -> resizeLater(dimensions) },
                onClipboardCopy = { text -> runCatching { clipboardCopy(text) } },
                autoDetectUrls = true,
                boldAsBright = true,
            )
            applyColorScheme(initialColorScheme)
            mutableState.value = TerminalSessionState.RUNNING
            readerJob = scope.launch(Dispatchers.IO) { readOutput() }
        }.onFailure { error ->
            closeProcess()
            mutableState.value = TerminalSessionState.ERROR(
                if (error is LinkageError) "Shell is unavailable" else "Shell could not start",
            )
        }
    }

    fun restart() {
        if (closed) return
        stopCurrentProcess()
        mutableState.value = TerminalSessionState.IDLE
        start()
    }

    fun send(bytes: ByteArray) {
        writes?.trySend(bytes.copyOf())
    }

    fun sendAfterStartup(command: String, delayMillis: Long = 350) {
        scope.launch {
            delay(delayMillis)
            if (!closed && mutableState.value == TerminalSessionState.RUNNING) {
                send((command + "\r").toByteArray(Charsets.UTF_8))
            }
        }
    }

    fun paste(text: String) {
        emulator?.pasteText(text)
    }

    fun applyColorScheme(scheme: TerminalColorScheme) {
        runCatching {
            emulator?.applyColorScheme(scheme.ansiColors, scheme.foreground, scheme.background)
        }
    }

    @Synchronized
    fun resize(rows: Int, columns: Int) {
        val fd = masterFd
        if (fd >= 0) runCatching { bridge.nativeResizePty(fd, rows, columns) }
    }

    private fun resizeLater(dimensions: TerminalDimensions) {
        val rowCount = dimensions.rows
        val columnCount = dimensions.columns
        scope.launch(Dispatchers.IO) { resize(rowCount, columnCount) }
    }

    private suspend fun readOutput() {
        val buffer = ByteArray(4096)
        var failed = false
        try {
            while (!closed) {
                val count = try {
                    input?.read(buffer) ?: -1
                } catch (_: IOException) {
                    break
                }
                if (count < 0) break
                if (count > 0) {
                    detectOAuth(buffer, count)
                    emulator?.writeInput(buffer, 0, count)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            failed = true
        }
        val pid = processId
        if (failed && pid > 0) {
            runCatching { bridge.nativeSignalProcessGroup(pid, SIGHUP) }
            runCatching { bridge.nativeSignalProcessGroup(pid, SIGTERM) }
            runCatching { bridge.nativeSignalProcessGroup(pid, SIGKILL) }
        }
        val result = withContext(Dispatchers.IO) {
            if (pid > 0) runCatching { bridge.nativeWaitForExit(pid) }.getOrDefault(-1) else 0
        }
        if (processId == pid) finishProcessHandles()
        if (!closed) {
            mutableState.value = if (failed) TerminalSessionState.ERROR("Shell stopped unexpectedly")
            else TerminalSessionState.EXITED(result)
        }
    }

    private fun stopCurrentProcess() {
        readerJob?.cancel()
        readerJob = null
        writerJob?.cancel()
        writerJob = null
        writes?.close()
        writes = null
        closeProcess()
    }

    @Synchronized
    private fun finishProcessHandles() {
        runCatching { descriptor?.close() }
        descriptor = null
        input = null
        output = null
        masterFd = -1
        processId = -1
        writes?.close()
        writes = null
    }

    @Synchronized
    private fun closeProcess() {
        val pid = processId
        val fd = masterFd
        if (pid > 0) {
            runCatching { bridge.nativeSignalProcessGroup(pid, SIGHUP) }
            runCatching { bridge.nativeSignalProcessGroup(pid, SIGTERM) }
            runCatching { bridge.nativeSignalProcessGroup(pid, SIGKILL) }
            cleanupScope.launch { bridge.nativeWaitForExit(pid) }
        }
        val adoptedDescriptor = descriptor
        runCatching { adoptedDescriptor?.close() }
        if (adoptedDescriptor == null && fd >= 0) runCatching { bridge.nativeCloseFd(fd) }
        descriptor = null
        input = null
        output = null
        masterFd = -1
        processId = -1
        runCatching { emulator?.close() }
        emulator = null
    }

    override fun close() {
        if (closed) return
        closed = true
        stopCurrentProcess()
        mutableState.value = TerminalSessionState.IDLE
        scope.coroutineContext[Job]?.cancel()
    }

    companion object {
        const val DEFAULT_ROWS = 24
        const val DEFAULT_COLUMNS = 80
        private const val SIGHUP = 1
        private const val SIGTERM = 15
        private const val SIGKILL = 9
    }
}
