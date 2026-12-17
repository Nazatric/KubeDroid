package dev.nazatric.kubedroid.core.agent

import kotlinx.serialization.Serializable

@Serializable
enum class AiProvider(
    val displayName: String,
    val envVar: String,
    val keyPortalUrl: String?,
    val probeUrl: String?,
) {
    ANTHROPIC("Anthropic", "ANTHROPIC_API_KEY", "https://console.anthropic.com/settings/keys", "https://api.anthropic.com/v1/models"),
    OPENAI("OpenAI", "OPENAI_API_KEY", "https://platform.openai.com/api-keys", "https://api.openai.com/v1/models"),
    GEMINI("Google Gemini", "GEMINI_API_KEY", "https://aistudio.google.com/apikey", "https://generativelanguage.googleapis.com/v1beta/models"),
    OPENROUTER("OpenRouter", "OPENROUTER_API_KEY", "https://openrouter.ai/keys", "https://openrouter.ai/api/v1/models"),
    CUSTOM("Custom", "CUSTOM_API_KEY", null, null),
}

@Serializable
enum class ProbeStatus { UNKNOWN, CONNECTED, INVALID_KEY, RATE_LIMITED, NO_INTERNET, SERVER_ERROR, INVALID_URL }

@Serializable
data class ProviderCredential(
    val apiKey: String,
    val baseUrl: String? = null,
    val lastProbeStatus: ProbeStatus = ProbeStatus.UNKNOWN,
) {
    override fun toString(): String = "ProviderCredential(apiKey=[REDACTED], baseUrl=$baseUrl, lastProbeStatus=$lastProbeStatus)"
}

data class ProviderCredentialStatus(
    val provider: AiProvider,
    val configured: Boolean,
    val maskedHint: String?,
    val probeStatus: ProbeStatus,
    val baseUrl: String? = null,
)

/** No secret values or Android APIs cross this boundary. */
interface TokenCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}
