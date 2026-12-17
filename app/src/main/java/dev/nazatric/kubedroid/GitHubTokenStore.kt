package dev.nazatric.kubedroid

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The credential is authenticated-encrypted with a non-exportable Android Keystore key. */
class GitHubTokenStore {
    fun save(token: String) {
        val cleanToken = token.trim()
        require((cleanToken.startsWith("gh") || cleanToken.startsWith("github_pat_")) && cleanToken.length in 20..256) { "That token does not look right" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(cleanToken.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val payload = ByteBuffer.allocate(4 + iv.size + encrypted.size).putInt(iv.size).put(iv).put(encrypted).array()
        val preferences = AppPreferences.instance
        preferences?.edit()?.putString(TOKEN_KEY, android.util.Base64.encodeToString(payload, android.util.Base64.NO_WRAP))?.apply()
            ?: throw IllegalStateException("Secure storage is not ready")
    }

    fun read(): String? {
        val encoded = AppPreferences.instance?.getString(TOKEN_KEY, null) ?: return null
        return runCatching {
            val bytes = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(bytes)
            val ivSize = buffer.int
            require(ivSize in 12..16 && buffer.remaining() > ivSize)
            val iv = ByteArray(ivSize).also { buffer.get(it) }
            val encrypted = ByteArray(buffer.remaining()).also { buffer.get(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            cipher.doFinal(encrypted).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    fun clear() { AppPreferences.instance?.edit()?.remove(TOKEN_KEY)?.apply() }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }
    }

    private object AppPreferences { var instance: android.content.SharedPreferences? = null }

    companion object {
        private const val KEY_ALIAS = "kubedroid.github.aes"
        private const val TOKEN_KEY = "github_token_aes_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        fun initialize(context: android.content.Context) {
            AppPreferences.instance = context.applicationContext.getSharedPreferences("secure_workspace", 0)
        }
    }
}
