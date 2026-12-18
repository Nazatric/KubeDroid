package dev.nazatric.kubedroid.gui

import java.security.SecureRandom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

data class GuiDesktopStatus(val installed: Boolean = false, val running: Boolean = false, val port: Int? = null)

/** Owns the helper-script lifecycle and authenticated VNC connection. */
class GuiDesktopController(
    private val runCommand: suspend (String, Map<String, String>) -> Pair<Boolean, String>,
    private val clientFactory: () -> RfbVncClient = ::RfbVncClient,
    private val startTimeoutMillis: Long = START_TIMEOUT_MILLIS,
) : AutoCloseable {
    @Volatile private var client: RfbVncClient? = null
    private var screenEntryChecked = false
    private var userStopped = false
    private var startLog = ""
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun status(): GuiDesktopStatus = withContext(Dispatchers.IO) {
        val (ok, output) = runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui status", emptyMap())
        if (!ok) return@withContext GuiDesktopStatus()
        val port = Regex("RUNNING (\\d+)").find(output)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val installed = output.lineSequence().any { it.trim() == "INSTALLED" }
        GuiDesktopStatus(installed, port != null, port)
    }

    suspend fun install(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui install", emptyMap())
    }

    suspend fun start(width: Int, height: Int, port: Int = DEFAULT_VNC_PORT): Result<RfbVncClient> {
        require(width in 480..1920 && height in 480..1920 && port in 5901..5999)
        val timeoutCloser = cleanupScope.launch {
            delay(startTimeoutMillis)
            client?.close()
        }
        return try {
            withTimeout(startTimeoutMillis) {
                withContext(Dispatchers.IO) {
                    stop()
                    val password = randomPassword()
                    val (success, output) = runCommand(
                        "bash /workspace/.kubedroid/bin/kubedroid-gui start $width $height $port",
                        mapOf("KUBEDROID_VNC_PASS" to password),
                    )
                    startLog = redactLog(output)
                    check(success && output.contains("READY $port")) { "Desktop could not start. Try again." }
                    val next = clientFactory()
                    client = next
                    try {
                        next.connect("127.0.0.1", port, password)
                    } catch (failure: Exception) {
                        next.close()
                        client = null
                        runCatching { runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap()) }
                        throw failure
                    }
                    next
                }
            }.let { Result.success(it) }
        } catch (timeout: TimeoutCancellationException) {
            startLog = "Desktop startup exceeded 20 seconds."
            client?.close(); client = null
            queueStop()
            Result.failure(IllegalStateException("Desktop took too long. Try again."))
        } catch (cancelled: CancellationException) {
            startLog = "Desktop startup was cancelled."
            client?.close(); client = null
            queueStop()
            throw cancelled
        } catch (failure: Exception) {
            startLog = redactLog(listOf(startLog, failure.message.orEmpty()).filter(String::isNotBlank).joinToString("\n"))
            Result.failure(IllegalStateException("Desktop could not start. Try again."))
        } finally {
            timeoutCloser.cancel()
        }
    }

    /** Starts one time when the Desktop view is first opened during this controller's lifetime. */
    suspend fun startOnDesktopEntry(width: Int, height: Int): Result<RfbVncClient>? {
        if (screenEntryChecked || userStopped) return null
        screenEntryChecked = true
        val current = status()
        if (!current.installed || current.running) return null
        return start(width, height)
    }

    fun markStoppedByUser() {
        userStopped = true
    }

    fun lastStartLog(): String = startLog

    suspend fun stop() = withContext(Dispatchers.IO) {
        client?.close(); client = null
        runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap())
    }

    suspend fun ports(excludePort: Int? = null): List<Int> = withContext(Dispatchers.IO) {
        val command = buildString {
            append("bash /workspace/.kubedroid/bin/kubedroid-gui ports")
            excludePort?.let { append(' '); append(it) }
        }
        val (ok, output) = runCommand(command, emptyMap())
        if (!ok) return@withContext emptyList<Int>()
        output.lineSequence().mapNotNull { line -> line.toIntOrNull() }
            .filter { port -> port in 1..65_535 }
            .distinct()
            .sorted()
            .toList()
    }

    fun currentClient(): RfbVncClient? = client

    override fun close() {
        client?.close(); client = null
        cleanupScope.launch { runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap()) }
    }

    private fun queueStop() {
        cleanupScope.launch { runCatching { runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap()) } }
    }

    private fun randomPassword(): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString(8) { repeat(8) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    private fun redactLog(value: String): String = value.lineSequence()
        .map { line -> line.replace(Regex("(?i)([A-Z0-9_]*(?:PASSWORD|PASS|TOKEN|SECRET)[A-Z0-9_]*\\s*[=:]\\s*)\\S+"), "${'$'}1[redacted]") }
        .filter { it.isNotBlank() }
        .toList()
        .takeLast(12)
        .joinToString("\n")

    companion object {
        const val DEFAULT_VNC_PORT = 5901
        const val START_TIMEOUT_MILLIS = 20_000L
    }
}
