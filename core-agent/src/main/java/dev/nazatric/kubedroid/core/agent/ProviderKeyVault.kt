package dev.nazatric.kubedroid.core.agent

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI

interface AtomicSecretStore {
    fun read(): ByteArray?
    fun writeAtomically(value: ByteArray)
}

class ProviderKeyVault(
    private val store: AtomicSecretStore,
    private val cipher: TokenCipher,
    private val json: Json = Json,
) {
    private val lock = Any()
    private var cached: MutableMap<AiProvider, ProviderCredential>? = null

    fun set(provider: AiProvider, apiKey: String, baseUrl: String? = null) = synchronized(lock) {
        require(apiKey.isNotBlank()) { "API key is required" }
        require(apiKey.none { it == '\n' || it == '\r' || it == '\u0000' }) { "Invalid API key" }
        val cleanBaseUrl = baseUrl?.trim()?.takeIf(String::isNotEmpty)
        cleanBaseUrl?.let { value ->
            require(value.length <= 2_048 && value.none { it.code < 0x20 || it.code == 0x7f }) { "Invalid provider URL" }
            val uri = runCatching { URI(value) }.getOrElse { throw IllegalArgumentException("Invalid provider URL") }
            require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
                "Invalid provider URL"
            }
        }
        val records = load()
        records[provider] = ProviderCredential(apiKey = apiKey.trim(), baseUrl = cleanBaseUrl)
        persist(records)
    }

    fun remove(provider: AiProvider) = synchronized(lock) {
        val records = load()
        records.remove(provider)
        persist(records)
    }

    fun get(provider: AiProvider): ProviderCredential? = synchronized(lock) { load()[provider] }

    fun allStatuses(): List<ProviderCredentialStatus> = synchronized(lock) {
        AiProvider.entries.map { provider ->
            val credential = load()[provider]
            ProviderCredentialStatus(
                provider = provider,
                configured = credential != null,
                maskedHint = credential?.apiKey?.takeLast(4)?.let { "••••$it" },
                probeStatus = credential?.lastProbeStatus ?: ProbeStatus.UNKNOWN,
                baseUrl = credential?.baseUrl,
            )
        }
    }

    fun updateProbe(provider: AiProvider, status: ProbeStatus) = synchronized(lock) {
        val records = load()
        val old = records[provider] ?: return@synchronized
        records[provider] = old.copy(lastProbeStatus = status)
        persist(records)
    }

    fun environment(): Map<String, String> = synchronized(lock) {
        buildMap {
            load().forEach { (provider, credential) ->
                put(provider.envVar, credential.apiKey)
                when (provider) {
                    AiProvider.GEMINI -> put("GOOGLE_API_KEY", credential.apiKey)
                    else -> Unit
                }
                credential.baseUrl?.let { baseUrl ->
                    val baseUrlNames = when (provider) {
                        AiProvider.ANTHROPIC -> listOf("ANTHROPIC_BASE_URL")
                        AiProvider.OPENAI -> listOf("OPENAI_BASE_URL")
                        AiProvider.GEMINI -> listOf("GEMINI_BASE_URL", "GOOGLE_API_BASE_URL")
                        AiProvider.OPENROUTER -> listOf("OPENROUTER_BASE_URL")
                        AiProvider.CUSTOM -> listOf("CUSTOM_BASE_URL")
                    }
                    baseUrlNames.forEach { put(it, baseUrl) }
                }
            }
        }
    }

    /** Use only for user-visible diagnostics; exact key contents are replaced before returning. */
    fun redact(message: String): String = synchronized(lock) {
        var safe = message
        load().values.forEach { credential -> if (credential.apiKey.isNotEmpty()) safe = safe.replace(credential.apiKey, "[REDACTED]") }
        safe
    }

    private fun load(): MutableMap<AiProvider, ProviderCredential> {
        cached?.let { return it }
        val stored = store.read() ?: return mutableMapOf<AiProvider, ProviderCredential>().also { cached = it }
        val plaintext = cipher.decrypt(stored)
        val decoded = try {
            json.decodeFromString<Map<AiProvider, ProviderCredential>>(plaintext.decodeToString())
        } finally {
            plaintext.fill(0)
        }
        return decoded.toMutableMap().also { cached = it }
    }

    private fun persist(records: MutableMap<AiProvider, ProviderCredential>) {
        val plaintext = json.encodeToString(records.toMap()).encodeToByteArray()
        try {
            val encrypted = cipher.encrypt(plaintext)
            try {
                store.writeAtomically(encrypted)
                cached = records
            } finally {
                encrypted.fill(0)
            }
        } finally {
            plaintext.fill(0)
        }
    }
}
