package ai.kubedroid.core.sandbox

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** SHA-256 helpers shared by the downloader and the pinned-asset verifiers. */
object Sha256 {
    private const val BUFFER = 64 * 1024

    fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    fun of(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return hex(digest.digest())
    }

    fun of(file: File): String = file.inputStream().use { of(it) }

    /**
     * Incremental digest that can be seeded with the bytes of an existing
     * partial download, so a resumed transfer still verifies as one file.
     */
    class Incremental {
        private val digest = MessageDigest.getInstance("SHA-256")

        fun seed(file: File): Incremental {
            if (!file.exists()) return this
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return this
        }

        fun update(buffer: ByteArray, length: Int): Incremental {
            digest.update(buffer, 0, length)
            return this
        }

        fun finish(): String = hex(digest.digest())
    }
}

/**
 * Pure resume logic for HTTP range downloads: given the bytes already on
 * disk and the server's response, decide whether to append, restart, or
 * treat the file as complete.
 */
object ResumePlanner {
    enum class Action { APPEND, RESTART, COMPLETE, FAIL }

    data class Plan(val action: Action, val reason: String)

    fun plan(existingBytes: Long, responseCode: Int, expectedSha256: String, existingSha: String?): Plan {
        val matches = existingSha != null && existingSha.equals(expectedSha256, ignoreCase = true)
        return when {
            matches -> Plan(Action.COMPLETE, "file already matches the pinned sha256")
            responseCode == 206 && existingBytes > 0 ->
                Plan(Action.APPEND, "server accepted range from $existingBytes")
            responseCode == 200 ->
                Plan(Action.RESTART, "server sent a full body (range unavailable)")
            responseCode == 416 && existingBytes > 0 ->
                Plan(Action.RESTART, "stale partial file rejected by server")
            else -> Plan(Action.FAIL, "unexpected HTTP $responseCode")
        }
    }
}
