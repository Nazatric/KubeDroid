package ai.kubedroid.core.data

import android.content.Context

/**
 * Phase C1 — Auto-Fallback Order (Settings -> Providers).
 *
 * When enabled, a 429/quota/rate-limit failure switches to the first
 * candidate present in [order] (ids as `provider/id`) and continues the
 * SAME conversation automatically; with an empty order the first
 * available candidate wins. Off by default — the inline
 * "Switch to <B> & Continue" bar always stays one tap away.
 */
class FallbackStore(context: Context) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        }

    /** Ordered `provider/id` preference; empty = first available. */
    var order: List<String>
        get() = prefs.getString(KEY_ORDER, null)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        set(value) {
            prefs.edit().putString(KEY_ORDER, value.joinToString(",")).apply()
        }

    private companion object {
        const val FILE = "kubedroid_fallback"
        const val KEY_ENABLED = "auto_enabled"
        const val KEY_ORDER = "order"
    }
}
