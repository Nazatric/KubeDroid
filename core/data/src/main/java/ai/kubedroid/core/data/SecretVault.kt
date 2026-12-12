package ai.kubedroid.core.data

/**
 * Read/write access to secrets (provider API keys, engine server passwords).
 * [KeystoreVault] is the production implementation; tests and previews use
 * [InMemorySecretVault]. The agent bridge depends only on this interface —
 * it never sees how material is protected at rest.
 */
interface SecretVault {
    suspend fun get(key: String): String?
    suspend fun set(key: String, value: String)
    suspend fun delete(key: String)
}

/** Canonical secret names shared between settings UI and the agent bridge. */
object VaultKeys {
    const val OPENCODE_SERVER_PASSWORD = "opencode_server_password"
    const val ANTHROPIC_API_KEY = "anthropic_api_key"
    const val OPENAI_API_KEY = "openai_api_key"
    const val DEEPSEEK_API_KEY = "deepseek_api_key"
    const val OPENROUTER_API_KEY = "openrouter_api_key"
    const val GEMINI_API_KEY = "gemini_api_key"
    const val GITHUB_API_KEY = "github_api_key"
    const val CUSTOM_OPENAI_BASE_URL = "custom_openai_base_url"
    const val CUSTOM_OPENAI_API_KEY = "custom_openai_api_key"

    /** Every provider secret the settings UI can write and the bridge reads. */
    val PROVIDER_KEYS: List<String> = listOf(
        ANTHROPIC_API_KEY,
        OPENAI_API_KEY,
        DEEPSEEK_API_KEY,
        OPENROUTER_API_KEY,
        GEMINI_API_KEY,
        GITHUB_API_KEY,
        CUSTOM_OPENAI_BASE_URL,
        CUSTOM_OPENAI_API_KEY,
    )
}

/** Test/preview vault — never used by production code paths. */
class InMemorySecretVault : SecretVault {
    private val values = mutableMapOf<String, String>()

    override suspend fun get(key: String): String? = synchronized(values) { values[key] }

    override suspend fun set(key: String, value: String) {
        synchronized(values) { values[key] = value }
    }

    override suspend fun delete(key: String) {
        synchronized(values) { values.remove(key) }
    }
}
