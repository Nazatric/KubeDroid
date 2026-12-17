package dev.nazatric.kubedroid

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.nazatric.kubedroid.core.agent.AtomicSecretStore
import dev.nazatric.kubedroid.core.agent.TokenCipher
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class ProviderVaultStorage(context: Context) : AtomicSecretStore, TokenCipher {
    private val file = File(File(context.applicationContext.filesDir, "auth"), "provider_keys.enc")
    private val temporary = File(file.parentFile, "${file.name}.tmp")

    @Synchronized
    override fun read(): ByteArray? = file.takeIf(File::isFile)?.readBytes()

    @Synchronized
    override fun writeAtomically(value: ByteArray) {
        require(file.parentFile?.let { it.exists() || it.mkdirs() } == true) { "Secure storage is unavailable" }
        FileOutputStream(temporary).use { output -> output.write(value); output.fd.sync() }
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        // The parent lives under app-private filesDir; platform default owner-only permissions apply.
    }

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plaintext)
        return ByteBuffer.allocate(4 + cipher.iv.size + encrypted.size).putInt(cipher.iv.size).put(cipher.iv).put(encrypted).array()
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(ciphertext)
        require(buffer.remaining() >= 4) { "Encrypted vault is invalid" }
        val ivLength = buffer.int
        require(ivLength in 12..16 && buffer.remaining() > ivLength) { "Encrypted vault is invalid" }
        val iv = ByteArray(ivLength).also(buffer::get)
        val payload = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return cipher.doFinal(payload)
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
            generateKey()
        }
    }

    companion object {
        private const val KEY_ALIAS = "kubedroid.provider-vault.aes"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
