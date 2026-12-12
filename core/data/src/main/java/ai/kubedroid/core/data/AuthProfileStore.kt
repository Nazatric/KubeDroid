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
 * P1.5-b3 storage seam: profile persistence behind an interface so the
 * canonical-slot routing rules are JVM-testable without Android
 * (no Robolectric in this repo — only junit + coroutines-test).
 */
interface ProfileStorage {
    fun readString(key: String): String?
    fun writeString(key: String, value: String)
    fun removeKey(key: String)
}

/** Production storage: the `kubedroid_auth_profiles` SharedPreferences. */
class SharedPreferencesProfileStorage(context: Context) : ProfileStorage {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun readString(key: String): String? = prefs.getString(key, null)

    override fun writeString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun removeKey(key: String) {
        prefs.edit().remove(key).apply()
    }

    private companion object {
        const val FILE = "kubedroid_auth_profiles"
    }
}

/**
 * Named multi-profile storage (Phase C1): several keys/accounts per
 * provider, one ACTIVE per provider. Activating an API-key profile
 * copies its secret into the canonical [VaultKeys] slot every existing
 * engine adapter already reads — routing to matching engines needs no
 * new plumbing. Account profiles rely on the engine's own container
 * credentials (created by the browser login flow).
 *
 * P1.5-b3 (device: `Gemini API key: Not set` despite active profiles
 * `gemini (API key)` / `ooo (API key)`): every mutation now emits
 * [ProviderKeyEvents.keysChanged] so the OpenCode serve restarts with
 * the new env AND the Settings row badges recompute live.
 */
class AuthProfileStore(
    private val storage: ProfileStorage,
    private val vault: SecretVault,
) {
    constructor(context: Context, vault: SecretVault) : this(
        SharedPreferencesProfileStorage(context),
        vault,
    )

    fun list(provider: String? = null): List<AuthProfile> =
        AuthProfilesCodec.decode(storage.readString(KEY_PROFILES))
            .let { if (provider == null) it else it.filter { p -> p.provider == provider } }

    fun activeId(provider: String): String? =
        storage.readString("$KEY_ACTIVE.$provider")

    private fun setActive(provider: String, id: String?) {
        val key = "$KEY_ACTIVE.$provider"
        if (id == null) storage.removeKey(key) else storage.writeString(key, id)
    }

    private fun persist(profiles: List<AuthProfile>) {
        storage.writeString(KEY_PROFILES, AuthProfilesCodec.encode(profiles))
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
        ProviderKeyEvents.keysChanged()
        return profile
    }

    suspend fun remove(id: String) {
        persist(list().filterNot { it.id == id })
        vault.delete(secretKey(id))
        list().forEach { p ->
            if (activeId(p.provider) == id) setActive(p.provider, null)
        }
        ProviderKeyEvents.keysChanged()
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
        ProviderKeyEvents.keysChanged()
    }

    suspend fun secretOf(id: String): String? = vault.get(secretKey(id))

    private fun secretKey(id: String) = "auth.secret.$id"

    /**
     * P1.5-b3 ROOT CAUSE: the settings dialog saves profiles under the
     * VAULT key form (`option.key` = `gemini_api_key`), while the
     * `when` only matched provider ids (`gemini`) — so the exact-match
     * fell through to `CUSTOM_OPENAI_API_KEY` and the canonical
     * `GEMINI_API_KEY` slot was never written (badge `Not set`, serve
     * restarted without the env, zero Gemini picker models). Accept
     * BOTH forms (and the `google` alias), plus the GitHub token slot
     * which previously also fell through to custom.
     */
    private fun canonicalKey(provider: String): String {
        val id = provider.lowercase()
            .removeSuffix("_api_key")
            .let { name -> if (name == "google") "gemini" else name }
        return when (id) {
            "anthropic" -> VaultKeys.ANTHROPIC_API_KEY
            "deepseek" -> VaultKeys.DEEPSEEK_API_KEY
            "openai" -> VaultKeys.OPENAI_API_KEY
            "openrouter" -> VaultKeys.OPENROUTER_API_KEY
            "gemini" -> VaultKeys.GEMINI_API_KEY
            "github" -> VaultKeys.GITHUB_API_KEY
            else -> VaultKeys.CUSTOM_OPENAI_API_KEY
        }
    }

    private companion object {
        const val KEY_PROFILES = "profiles"
        const val KEY_ACTIVE = "active"
    }
}
