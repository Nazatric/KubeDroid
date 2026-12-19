package dev.nazatric.kubedroid.agent.acp

import kotlinx.coroutines.flow.Flow

interface AcpTransport : AutoCloseable {
    val incomingLines: Flow<String>
    fun stderrTail(maxLines: Int = 8): List<String> = emptyList()
    fun redact(value: String): String = value
    suspend fun sendLine(line: String)
    override fun close()
}

fun interface AcpTransportFactory {
    suspend fun create(agent: AcpAgentCapability, workspaceLinuxPath: String): AcpTransport
}

sealed interface AcpClientReply {
    data class Success(val result: kotlinx.serialization.json.JsonElement) : AcpClientReply
    data class Failure(val code: Int, val message: String) : AcpClientReply
}

fun interface AcpClientRequestHandler {
    suspend fun handle(request: AcpInboundFrame.Request): AcpClientReply?
}
