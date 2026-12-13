package ai.kubedroid.feature.settings

import ai.kubedroid.core.data.ProviderConfigRules
import ai.kubedroid.core.data.ProviderKeyEvents
import ai.kubedroid.core.data.SecretVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One row badge's identity: the vault key (+ custom-endpoint flag). */
data class ProviderBadgeOption(val key: String, val custom: Boolean = false)

/**
 * P1.6 device (video_2.mp4 00:28–00:38): the Gemini API-key row flipped
 * `Configured` → `Not set` the millisecond its dialog closed. Root
 * cause: the badge map had TWO independent writers — the keysChanged
 * collector (fresh vault reads) and the dialog's `onDone` optimistic
 * put — racing a full-map replace, so a close-time recompute could
 * overwrite the fresh save with a stale read of the same vault.
 *
 * This class is the SINGLE source of truth: every emission is a fresh
 * read of [ProviderKeyEvents]' backing vault (via
 * [ProviderConfigRules.isConfigured]), there is no other writer, and a
 * refresh after dialog close can only re-read reality — if the save
 * landed, the key is there and the badge stays `Configured`. Proven by
 * `ProviderBadgeStateTest`.
 */
class ProviderBadgeState(
    private val vault: SecretVault,
    private val options: List<ProviderBadgeOption>,
) {
    private val _configured = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val configured: StateFlow<Map<String, Boolean>> = _configured.asStateFlow()

    /** The ONLY writer: reads every option back from the vault. */
    suspend fun refresh() {
        val previous = _configured.value
        val next = LinkedHashMap<String, Boolean>(options.size)
        for (option in options) {
            // P2 (video_1.mp4 00:28–00:38): a transient keychain read
            // failure (logcat: "crypto: failed to load secret") must
            // NEVER flip a real Configured → Not set — keep the last
            // known truth instead; only a successful read may change it.
            next[option.key] = runCatching {
                ProviderConfigRules.isConfigured(vault, option.key, option.custom)
            }.getOrDefault(previous[option.key] ?: false)
        }
        _configured.value = next
    }

    /** Initial read, then live re-read on every vault mutation event. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        refresh()
        ProviderKeyEvents.events.collect { refresh() }
    }
}
