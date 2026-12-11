package ai.kubedroid.core.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM vault backed by the Android Keystore. The key never leaves
 * secure hardware; only nonce + ciphertext are persisted (framing in
 * [VaultCodec]). Plaintext is cached after first read so bootstrap env
 * injection stays synchronous with process spawn.
 *
 * Persistence is injected (`save(key, storedOrNull)`) so the class depends
 * on neither Context nor DataStore; the app wires DataStore at composition.
 * The suspend surface holds no suspension points — crypto is blocking — so
 * a plain monitor keeps get/set/delete atomic.
 */
class KeystoreVault(
    private val load: (String) -> String?,
    private val save: (String, String?) -> Unit,
) : SecretVault {

    private val lock = Any()
    private val cache = mutableMapOf<String, String>()

    override suspend fun get(key: String): String? = synchronized(lock) {
        cache[key]?.let { return@synchronized it }
        val stored = load(key) ?: return@synchronized null
        val (nonce, ciphertext) = VaultCodec.decode(stored) ?: return@synchronized null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, nonce))
        val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        cache[key] = plaintext
        plaintext
    }

    override suspend fun set(key: String, value: String): Unit = synchronized(lock) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val stored = VaultCodec.encode(cipher.iv, cipher.doFinal(value.toByteArray(Charsets.UTF_8)))
        save(key, stored)
        cache[key] = value
    }

    override suspend fun delete(key: String): Unit = synchronized(lock) {
        save(key, null)
        cache.remove(key)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "kubedroid_secret_vault"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
    }
}
