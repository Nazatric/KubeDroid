package ai.kubedroid.core.agentbridge

import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow

/**
 * [contentType] is the response `Content-Type` header (P1.5-b1: the
 * prefix probe needs it to tell a real JSON API from OpenCode's Web-UI
 * SPA, which answers `200 text/html` on ANY unknown unprefixed route).
 */
data class HttpResult(
    val status: Int,
    val body: String,
    val contentType: String = "",
)

/**
 * Minimal HTTP surface the adapters need. Production uses [UrlHttpTransport]
 * (HttpURLConnection — no extra dependency); tests inject fakes so protocol
 * logic runs without a server.
 */
interface HttpTransport {
    suspend fun get(url: String, headers: Map<String, String>): HttpResult

    suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult

    /** Long-lived SSE body as a line stream; cancellation closes the connection. */
    fun sseLines(url: String, headers: Map<String, String>): Flow<String>
}

class UrlHttpTransport : HttpTransport {

    override suspend fun get(url: String, headers: Map<String, String>): HttpResult =
        request("GET", url, headers, body = null)

    override suspend fun post(url: String, headers: Map<String, String>, body: String): HttpResult =
        request("POST", url, headers, body)

    override fun sseLines(url: String, headers: Map<String, String>): Flow<String> = flow {
        val connection = open("GET", url, headers)
        try {
            connection.connect()
            val status = connection.responseCode
            if (status !in 200..299) {
                throw HttpTransportException("SSE $url HTTP $status")
            }
            connection.inputStream.bufferedReader().use { reader: BufferedReader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    emit(line)
                }
            }
        } finally {
            connection.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
    ): HttpResult {
        val connection = open(method, url, headers)
        try {
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""
            return HttpResult(status, text, connection.contentType ?: "")
        } finally {
            connection.disconnect()
        }
    }

    private fun open(method: String, url: String, headers: Map<String, String>): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 10_000
        connection.readTimeout = 30_000
        for ((name, value) in headers) connection.setRequestProperty(name, value)
        return connection
    }
}

class HttpTransportException(message: String) : IllegalStateException(message)
