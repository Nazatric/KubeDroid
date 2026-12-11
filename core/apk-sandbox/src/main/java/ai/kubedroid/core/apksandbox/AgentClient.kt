package ai.kubedroid.core.apksandbox

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Client half of the agent socket: MCP tool handlers send one request,
 * block (IO dispatcher, bounded timeout) for one response line.
 */
object AgentClient {

    suspend fun request(
        request: AgentProtocol.Request,
        timeoutMs: Long = 10_000,
    ): AgentProtocol.Response = withContext(Dispatchers.IO) {
        withTimeout(timeoutMs) {
            LocalSocket().use { socket ->
                socket.connect(
                    LocalSocketAddress(
                        AgentProtocol.SOCKET_NAME,
                        LocalSocketAddress.Namespace.ABSTRACT,
                    ),
                )
                socket.soTimeout = timeoutMs.toInt()
                val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
                writer.write(AgentProtocol.encodeRequest(request))
                writer.newLine()
                writer.flush()
                val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
                val line = reader.readLine()
                    ?: return@withTimeout AgentProtocol.error(
                        request.id,
                        "agent closed the connection without a response",
                    )
                AgentProtocol.decodeResponse(line)
            }
        }
    }

    /** Convenience: payload of a successful response or throws the error. */
    suspend fun payload(request: AgentProtocol.Request, timeoutMs: Long = 10_000): String {
        val response = request(request, timeoutMs)
        if (!response.ok) throw IllegalStateException(response.message)
        return response.payload
    }
}
