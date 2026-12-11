package ai.kubedroid.core.data

import android.content.Context

/**
 * Production [SecretVault] wiring: [KeystoreVault] (AES-256-GCM, hardware
 * backed) persisting its ciphertext blobs in a private SharedPreferences
 * file. Only ciphertext ever touches disk; the AES key lives in Android
 * Keystore and never leaves it. SharedPreferences is used — not DataStore —
 * because the vault's injected storage must be blocking: reads happen inside
 * the vault's monitor while spawning engine processes.
 */
class VaultStore(context: Context) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    val vault: SecretVault = KeystoreVault(
        load = { key -> prefs.getString(key, null) },
        save = { key, value ->
            prefs.edit().apply {
                if (value == null) remove(key) else putString(key, value)
            }.apply()
        },
    )

    private companion object {
        const val FILE = "kubedroid_vault"
    }
}
