package ai.kubedroid.core.data

import android.content.Context
import java.util.UUID

/** Which kind of credential a named profile holds. */
enum class AuthProfileKind { API_KEY, ACCOUNT }

/**
 * Phase C1 — one NAMED credential slot per provider. API keys live in
 * the [SecretVault] under `auth.secret.<id>`; account profiles mark an
 * in-container engine login (e.g. `claude auth login` inside /root)
 * whose tokens the CLI owns itself.
 */
data class AuthProfile(
    val id: String,
    val provider: String,
    val kind: AuthProfileKind,
    val name: String,
    val baseUrl: String? = null,
)

/**
 * Delimited codec for the profile list (unit separators — display
 * names may contain anything). Pure, JVM-tested; no JSON dependency.
 */
object AuthProfilesCodec {
    private const val RECORD = '\u001e'
    private const val FIELD = '\u001f'

    fun encode(profiles: List<AuthProfile>): String = profiles.joinToString(RECORD.toString()) { p ->
        listOf(
            p.id,
            p.provider,
            p.kind.name,
            p.name,
            p.baseUrl ?: "",
        ).joinToString(FIELD.toString())
    }

    fun decode(raw: String?): List<AuthProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(RECORD).mapNotNull { record ->
            val parts = record.split(FIELD)
            if (parts.size < 5) return@mapNotNull null
            val kind = parts[2].let { name ->
                AuthProfileKind.entries.firstOrNull { it.name == name }
            } ?: return@mapNotNull null
            AuthProfile(
                id = parts[0],
                provider = parts[1],
                kind = kind,
                name = parts[3],
                baseUrl = parts[4].ifBlank { null },
            )
        }
    }
}

/**
 * Named multi-profile storage (Phase C1): several keys/accounts per
 * provider, one ACTIVE per provider. Activating an API-key profile
 * copies its secret into the canonical [VaultKeys] slot every existing
 * engine adapter already reads — routing to matching engines needs no
 * new plumbing. Account profiles rely on the engine's own container
 * credentials (created by the browser login flow).
 */
class AuthProfileStore(context: Context, private val vault: SecretVault) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun list(provider: String? = null): List<AuthProfile> =
        AuthProfilesCodec.decode(prefs.getString(KEY_PROFILES, null))
            .let { if (provider == null) it else it.filter { p -> p.provider == provider } }

    fun activeId(provider: String): String? =
        prefs.getString("$KEY_ACTIVE.$provider", null)

    private fun setActive(provider: String, id: String?) {
        prefs.edit().apply {
            if (id == null) remove("$KEY_ACTIVE.$provider")
            else putString("$KEY_ACTIVE.$provider", id)
        }.apply()
    }

    private fun persist(profiles: List<AuthProfile>) {
        prefs.edit().putString(KEY_PROFILES, AuthProfilesCodec.encode(profiles)).apply()
    }

    /** Saves an API-key profile (secret -> vault) and activates it. */
    suspend fun saveApiKey(
        provider: String,
        name: String,
        key: String,
        baseUrl: String? = null,
    ): AuthProfile {
        val profile = AuthProfile(
            id = "p-" + UUID.randomUUID().toString().take(8),
            provider = provider,
            kind = AuthProfileKind.API_KEY,
            name = name.ifBlank { provider },
            baseUrl = baseUrl,
        )
        vault.set(secretKey(profile.id), key)
        persist(list() + profile)
        activate(profile)
        return profile
    }

    /** Marks an engine-owned browser login as connected. */
    fun saveAccount(provider: String, name: String): AuthProfile {
        val profile = AuthProfile(
            id = "a-" + UUID.randomUUID().toString().take(8),
            provider = provider,
            kind = AuthProfileKind.ACCOUNT,
            name = name.ifBlank { "$provider account" },
        )
        persist(list() + profile)
        setActive(provider, profile.id)
        return profile
    }

    suspend fun remove(id: String) {
        persist(list().filterNot { it.id == id })
        vault.delete(secretKey(id))
        list().forEach { p ->
            if (activeId(p.provider) == id) setActive(p.provider, null)
        }
    }

    /**
     * Routes the profile to its engine: API keys are copied into the
     * canonical vault slot adapters already read; accounts are marked
     * active (their tokens live in the container's own auth store).
     */
    suspend fun activate(profile: AuthProfile) {
        when (profile.kind) {
            AuthProfileKind.API_KEY -> {
                val secret = vault.get(secretKey(profile.id)) ?: return
                vault.set(canonicalKey(profile.provider), secret)
                if (profile.provider == "custom" && profile.baseUrl != null) {
                    vault.set(VaultKeys.CUSTOM_OPENAI_BASE_URL, profile.baseUrl)
                }
            }
            AuthProfileKind.ACCOUNT -> Unit
        }
        setActive(profile.provider, profile.id)
    }

    suspend fun secretOf(id: String): String? = vault.get(secretKey(id))

    private fun secretKey(id: String) = "auth.secret.$id"

    private fun canonicalKey(provider: String): String = when (provider) {
        "anthropic" -> VaultKeys.ANTHROPIC_API_KEY
        "deepseek" -> VaultKeys.DEEPSEEK_API_KEY
        "openai" -> VaultKeys.OPENAI_API_KEY
        "openrouter" -> VaultKeys.OPENROUTER_API_KEY
        "gemini" -> VaultKeys.GEMINI_API_KEY
        else -> VaultKeys.CUSTOM_OPENAI_API_KEY
    }

    private companion object {
        const val FILE = "kubedroid_auth_profiles"
        const val KEY_PROFILES = "profiles"
        const val KEY_ACTIVE = "active"
    }
}
