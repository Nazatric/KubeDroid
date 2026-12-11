package ai.kubedroid.core.data

/**
 * Wire format for secrets at rest: `v1:<base64 nonce>:<base64 ciphertext>`.
 * Pure framing logic (no crypto) so it is unit-testable on the JVM; the
 * AES-256-GCM operations live in [KeystoreVault] where the Android Keystore
 * provider is available.
 */
object VaultCodec {
    private const val PREFIX = "v1"

    fun encode(nonce: ByteArray, ciphertext: ByteArray): String =
        "$PREFIX:${nonce.toBase64()}:${ciphertext.toBase64()}"

    /** Returns nonce + ciphertext, or null when the framing is not ours. */
    fun decode(stored: String): Pair<ByteArray, ByteArray>? {
        val parts = stored.split(":")
        if (parts.size != 3 || parts[0] != PREFIX) return null
        val nonce = parts[1].fromBase64() ?: return null
        val ciphertext = parts[2].fromBase64() ?: return null
        if (nonce.isEmpty() || ciphertext.isEmpty()) return null
        return nonce to ciphertext
    }

    private fun ByteArray.toBase64(): String =
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(this)

    private fun String.fromBase64(): ByteArray? = try {
        java.util.Base64.getUrlDecoder().decode(this)
    } catch (_: IllegalArgumentException) {
        null
    }
}
