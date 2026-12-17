package dev.nazatric.kubedroid.core.agent

import java.io.IOException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class ProviderProbe(
    private val vault: ProviderKeyVault,
    private val connectionFactory: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection },
) {
    fun probe(provider: AiProvider): ProbeStatus {
        val credential = vault.get(provider) ?: return ProbeStatus.UNKNOWN
        val endpoint = credential.baseUrl?.let { normalizeEndpoint(it, provider) } ?: provider.probeUrl
            ?: return mark(provider, ProbeStatus.INVALID_URL)
        val uri = try { URI(endpoint) } catch (_: Exception) { return mark(provider, ProbeStatus.INVALID_URL) }
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) return mark(provider, ProbeStatus.INVALID_URL)
        val parsed = try { uri.toURL() } catch (_: Exception) { return mark(provider, ProbeStatus.INVALID_URL) }
        val result = try {
            connectionFactory(parsed).let { connection ->
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.instanceFollowRedirects = false
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/json")
                if (provider == AiProvider.GEMINI) {
                    connection.setRequestProperty("x-goog-api-key", credential.apiKey)
                } else {
                    connection.setRequestProperty("Authorization", "Bearer ${credential.apiKey}")
                    if (provider == AiProvider.ANTHROPIC) {
                        connection.setRequestProperty("x-api-key", credential.apiKey)
                        connection.setRequestProperty("anthropic-version", "2023-06-01")
                    }
                }
                val code = connection.responseCode
                connection.disconnect()
                when (code) {
                    in 200..299 -> ProbeStatus.CONNECTED
                    401, 403 -> ProbeStatus.INVALID_KEY
                    429 -> ProbeStatus.RATE_LIMITED
                    in 500..599 -> ProbeStatus.SERVER_ERROR
                    else -> ProbeStatus.SERVER_ERROR
                }
            }
        } catch (_: IOException) {
            ProbeStatus.NO_INTERNET
        } catch (_: Exception) {
            ProbeStatus.SERVER_ERROR
        }
        vault.updateProbe(provider, result)
        return result
    }

    private fun mark(provider: AiProvider, status: ProbeStatus): ProbeStatus {
        vault.updateProbe(provider, status)
        return status
    }

    private fun normalizeEndpoint(base: String, provider: AiProvider): String {
        val clean = base.trimEnd('/')
        val suffix = if (provider == AiProvider.GEMINI) "/v1beta/models" else "/v1/models"
        val versionPath = if (provider == AiProvider.GEMINI) "/v1beta" else "/v1"
        return when {
            clean.endsWith(suffix) -> clean
            clean.endsWith(versionPath) -> "$clean/models"
            else -> clean + suffix
        }
    }
}
