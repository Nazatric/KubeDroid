package dev.nazatric.kubedroid.gui

import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GuiDesktopStatus(val installed: Boolean = false, val running: Boolean = false, val port: Int? = null)

/** Owns the helper-script lifecycle and authenticated VNC connection. */
class GuiDesktopController(
    private val runCommand: suspend (String, Map<String, String>) -> Pair<Boolean, String>,
    private val clientFactory: () -> RfbVncClient = ::RfbVncClient,
) : AutoCloseable {
    private var client: RfbVncClient? = null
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

    suspend fun start(width: Int, height: Int, port: Int = DEFAULT_VNC_PORT): Result<RfbVncClient> = withContext(Dispatchers.IO) {
        runCatching {
            require(width in 480..1920 && height in 480..1920 && port in 5901..5999)
            stop()
            val password = randomPassword()
            val (success, output) = runCommand(
                "bash /workspace/.kubedroid/bin/kubedroid-gui start $width $height $port",
                mapOf("KUBEDROID_VNC_PASS" to password),
            )
            check(success && output.contains("READY $port")) { output.lineSequence().lastOrNull().orEmpty().ifBlank { "Could not start desktop" } }
            val next = clientFactory()
            try {
                next.connect("127.0.0.1", port, password)
            } catch (failure: Exception) {
                next.close()
                runCatching { runCommand("bash /workspace/.kubedroid/bin/kubedroid-gui stop", emptyMap()) }
                throw failure
            }
            client = next
            next
        }
    }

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

    private fun randomPassword(): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString(8) { repeat(8) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    companion object { const val DEFAULT_VNC_PORT = 5901 }
}
