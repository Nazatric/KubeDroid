package dev.nazatric.kubedroid.core.agent

import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderProbeTest {
    private class MemoryStore : AtomicSecretStore {
        var bytes: ByteArray? = null
        override fun read() = bytes?.copyOf()
        override fun writeAtomically(value: ByteArray) { bytes = value.copyOf() }
    }

    private class Cipher : TokenCipher {
        override fun encrypt(plaintext: ByteArray) = plaintext.copyOf()
        override fun decrypt(ciphertext: ByteArray) = ciphertext.copyOf()
    }

    private class Response(url: URL, private val response: Int) : HttpsURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = response
        override fun getCipherSuite(): String = "test"
        override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
        override fun getServerCertificates(): Array<java.security.cert.Certificate> = emptyArray()
        override fun getPeerPrincipal(): java.security.Principal = java.security.Principal { "test" }
        override fun getLocalPrincipal(): java.security.Principal? = null
    }

    @Test fun geminiKeyIsSentOnlyAsDedicatedHeaderAndStatusPersists() {
        val vault = ProviderKeyVault(MemoryStore(), Cipher()).also { it.set(AiProvider.GEMINI, "gem-private") }
        var observed: HttpsURLConnection? = null
        val probe = ProviderProbe(vault) { url -> Response(url, 200).also { observed = it } }
        assertEquals(ProbeStatus.CONNECTED, probe.probe(AiProvider.GEMINI))
        assertEquals("gem-private", observed!!.getRequestProperty("x-goog-api-key"))
        assertNull(observed!!.getRequestProperty("Authorization"))
        assertEquals(8_000, observed!!.connectTimeout)
        assertEquals(8_000, observed!!.readTimeout)
        assertEquals(ProbeStatus.CONNECTED, vault.allStatuses().first { it.provider == AiProvider.GEMINI }.probeStatus)
    }

    @Test fun mapsInvalidKeyAndRateLimitResponses() {
        val vault = ProviderKeyVault(MemoryStore(), Cipher()).also { it.set(AiProvider.OPENAI, "openai-private") }
        assertEquals(ProbeStatus.INVALID_KEY, ProviderProbe(vault) { Response(it, 401) }.probe(AiProvider.OPENAI))
        assertEquals(ProbeStatus.RATE_LIMITED, ProviderProbe(vault) { Response(it, 429) }.probe(AiProvider.OPENAI))
        assertTrue(vault.allStatuses().first { it.provider == AiProvider.OPENAI }.configured)
    }
}
