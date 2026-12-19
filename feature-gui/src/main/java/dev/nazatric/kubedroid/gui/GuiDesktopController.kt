package dev.nazatric.kubedroid.gui

import java.security.SecureRandom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import dev.nazatric.kubedroid.core.runtime.DiagnosticSecretRedactor

data class GuiDesktopStatus(val installed: Boolean = false, val running: Boolean = false, val port: Int? = null)

/** Owns the helper-script lifecycle and authenticated VNC connection. */
class GuiDesktopController(
    private val runCommand: suspend (String, Map<String, String>) -> Pair<Boolean, String>,
    private val clientFactory: () -> RfbVncClient = ::RfbVncClient,
    private val startTimeoutMillis: Long = START_TIMEOUT_MILLIS,
    private val runCommandStreaming: (suspend (String, Map<String, String>, (String) -> Unit) -> Pair<Boolean, String>)? = null,
    private val workspaceDirectory: java.io.File? = null,
    private val diagnostic: (String, String) -> Unit = { _, _ -> },
) : AutoCloseable {
    @Volatile private var client: RfbVncClient? = null
    private var screenEntryChecked = false
    private var userStopped = false
    private var startLog = ""
    @Volatile private var knownStatus: GuiDesktopStatus? = null
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun status(): GuiDesktopStatus = refreshStatus()

    suspend fun refreshStatus(): GuiDesktopStatus = withContext(Dispatchers.IO) {
        val (ok, output) = try {
            runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui status", emptyMap())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withContext knownStatus ?: GuiDesktopStatus()
        }
        if (!ok) return@withContext knownStatus ?: GuiDesktopStatus()
        val installed = when {
            output.lineSequence().any { it.trim() == "INSTALLED" } -> true
            output.lineSequence().any { it.trim() == "NOT_INSTALLED" } -> false
            else -> return@withContext knownStatus ?: GuiDesktopStatus()
        }
        val port = Regex("RUNNING (\\d+)").find(output)?.groupValues?.getOrNull(1)?.toIntOrNull()
        GuiDesktopStatus(installed, port != null, port).also { knownStatus = it }
    }

    suspend fun install(onOutput: (String) -> Unit = {}): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val command = "bash /workspace/.kubedroid/bin/kubedroid-gui install"
            val result = runCommandStreaming?.invoke(command, emptyMap()) { line -> onOutput(redactLog(line)) }
                ?: runCommand(command, emptyMap()).also { output ->
                    output.second.lineSequence().filter(String::isNotBlank).forEach { onOutput(redactLog(it)) }
                }
            if (result.first) knownStatus = GuiDesktopStatus(installed = true)
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            false to redactLog(failure.message ?: "Could not install desktop packages")
        }
    }

    suspend fun start(width: Int, height: Int, port: Int = DEFAULT_VNC_PORT): Result<RfbVncClient> {
        require(width in 480..1920 && height in 480..1920 && port in 5901..5999)
        startLog = ""
        return try {
            val connected = withTimeout(startTimeoutMillis) {
                withContext(Dispatchers.IO) {
                    stop()
                    val password = randomPassword()
                    writePasswordFile(password)
                    diagnostic("start", "port=$port size=${width}x$height")
                    val (success, output) = runCommand(
                        "bash /workspace/.kubedroid/bin/kubedroid-gui start $width $height $port",
                        emptyMap(),
                    )
                    startLog = redactLog(output)
                    check(success && output.contains("READY $port")) { "Desktop startup failed" }
                    val next = clientFactory()
                    next.setDiagnosticSink { event, details -> diagnostic(event, details) }
                    client = next
                    try {
                        next.connect("127.0.0.1", port, password)
                        knownStatus = GuiDesktopStatus(installed = true, running = true, port = port)
                    } catch (failure: Exception) {
                        next.close()
                        client = null
                        runCatching { runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap()) }
                        throw failure
                    }
                    next
                }
            }
            Result.success(connected)
        } catch (timeout: TimeoutCancellationException) {
            client?.close(); client = null
            val diagnostics = withContext(Dispatchers.IO) {
                runCatching { runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap()) }
                runCatching {
                    runCommand("[ ! -f /tmp/kubedroid-xvnc.log ] || tail -n 30 /tmp/kubedroid-xvnc.log", emptyMap()).second
                }.getOrDefault("")
            }
            startLog = redactLog("Desktop took too long to start.\n$diagnostics")
            diagnostic("error", "desktop startup timed out")
            Result.failure(IllegalStateException("Desktop could not start. Check details or retry."))
        } catch (cancelled: CancellationException) {
            client?.close(); client = null
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap()) }
            }
            startLog = "Desktop startup was cancelled."
            throw cancelled
        } catch (failure: Exception) {
            startLog = redactLog(listOf(startLog, failure.message.orEmpty()).filter(String::isNotBlank).joinToString("\n"))
            diagnostic("error", redactLog(failure.message ?: "desktop startup failed"))
            Result.failure(IllegalStateException("Desktop could not start. Check details or retry."))
        }
    }

    /** Starts one time when the Desktop view is first opened during this controller's lifetime. */
    suspend fun startOnDesktopEntry(width: Int, height: Int): Result<RfbVncClient>? {
        if (screenEntryChecked || userStopped) return null
        val current = status()
        if (!current.installed || (current.running && client != null)) return null
        screenEntryChecked = true
        return try {
            start(width, height)
        } catch (cancelled: CancellationException) {
            screenEntryChecked = false
            throw cancelled
        }
    }

    fun markStoppedByUser() {
        userStopped = true
    }

    fun lastStartLog(): String = startLog

    suspend fun stop() = withContext(Dispatchers.IO) {
        client?.close(); client = null
        val result = runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap())
        if (result.first) knownStatus = knownStatus?.copy(running = false, port = null)
        result
    }

    suspend fun launchQuickApp(name: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        require(name in QUICK_APPS) { "Choose a supported desktop app" }
        try {
            runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui app $name", emptyMap())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            false to (failure.message ?: "Could not open desktop app")
        }
    }

    suspend fun ports(excludePort: Int? = null): List<Int> = withContext(Dispatchers.IO) {
        val command = buildString {
            append("bash /workspace/.kubedroid/bin/kubedroid-gui ports")
            excludePort?.let { append(' '); append(it) }
        }
        val (ok, output) = try {
            runCommand(command, emptyMap())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withContext emptyList<Int>()
        }
        if (!ok) return@withContext emptyList<Int>()
        output.lineSequence().mapNotNull { line -> line.toIntOrNull() }
            .filter { port -> port in 1..65_535 }
            .distinct()
            .sorted()
            .toList()
    }

    fun currentClient(): RfbVncClient? = client

    fun agentContext(status: GuiDesktopStatus? = knownStatus): String = when {
        status?.running == true ->
            "KubeDroid reports the Linux desktop running. Use desktop.status to verify its current state and desktop.open_app only for terminal, browser, or files."
        status?.installed == true ->
            "KubeDroid reports the Linux desktop installed but not running. Use desktop.status before saying it is open."
        status?.installed == false ->
            "KubeDroid reports desktop packages are not installed. Do not claim Linux apps are open."
        else ->
            "Linux desktop status has not been checked yet. Use desktop.status before describing the live desktop."
    }

    override fun close() {
        client?.close(); client = null
        cleanupScope.launch { runCatching { runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap()) } }
    }

    private fun writePasswordFile(password: String) {
        val directory = workspaceDirectory ?: return
        val safeDirectory = directory.canonicalFile
        val kubedroidDirectory = java.io.File(safeDirectory, ".kubedroid")
        check(kubedroidDirectory.exists() || kubedroidDirectory.mkdirs()) { "Could not prepare desktop credentials" }
        check(kubedroidDirectory.canonicalFile.parentFile == safeDirectory) { "Could not secure desktop credentials" }
        val file = java.io.File(kubedroidDirectory, "gui.passwd")
        if (file.exists()) check(file.delete()) { "Could not replace desktop credentials" }
        check(file.createNewFile()) { "Could not create desktop credentials" }
        check(file.setReadable(false, false) && file.setWritable(false, false) && file.setExecutable(false, false) &&
            file.setReadable(true, true) && file.setWritable(true, true)) { "Could not secure desktop credentials" }
        file.writeBytes(RfbVncPasswdFileEncoder.encode(password))
    }

    private fun randomPassword(): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString(8) { repeat(8) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    private fun redactLog(value: String): String = value.lineSequence()
        .map { line -> DiagnosticSecretRedactor.redact(line).replace(Regex("(?i)([A-Z0-9_]*(?:PASSWORD|PASS|TOKEN|SECRET)[A-Z0-9_]*\\s*[=:]\\s*)\\S+"), "${'$'}1[redacted]") }
        .filter { it.isNotBlank() }
        .toList()
        .takeLast(12)
        .joinToString("\n")

    companion object {
        val QUICK_APPS = setOf("terminal", "browser", "files")
        const val DEFAULT_VNC_PORT = 5901
        const val START_TIMEOUT_MILLIS = 20_000L
    }
}
