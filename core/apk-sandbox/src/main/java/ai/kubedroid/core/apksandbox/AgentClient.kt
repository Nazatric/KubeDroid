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
                    ?: return@withTimeout AgentProtocol.Response.Error(
                        request.id,
                        "agent closed the connection without a response",
                    )
                AgentProtocol.decodeResponse(line)
            }
        }
    }

    /** Convenience: payload of [AgentProtocol.Response.Ok] or throws the error. */
    suspend fun payload(request: AgentProtocol.Request, timeoutMs: Long = 10_000): String {
        when (val response = request(request, timeoutMs)) {
            is AgentProtocol.Response.Ok -> return response.payload
            is AgentProtocol.Response.Error -> throw IllegalStateException(response.message)
        }
    }
}
