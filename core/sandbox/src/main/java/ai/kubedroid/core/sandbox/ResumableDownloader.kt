package ai.kubedroid.core.sandbox

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Resumable, pin-verified downloader with real byte progress.
 *
 * - Partial files survive cancellation: the next call resumes with an HTTP
 *   `Range` request from the current length.
 * - The transfer digest is seeded from the existing partial bytes, so the
 *   final SHA-256 always covers the whole file, resumed or not.
 * - Progress is throttled to ~10 updates/second; the pipeline forwards it
 *   to the UI (`LinearWavyProgressIndicator`) as bytes/total.
 * - Any network or digest failure throws with the URL and expected/actual
 *   digests; the stage shows the technical message and offers Retry.
 */
class ResumableDownloader(private val paths: SandboxPaths) {

    data class Result(
        val file: File,
        val bytes: Long,
        val resumedFrom: Long,
        val alreadyComplete: Boolean,
    )

    companion object {
        private const val BUFFER = 64 * 1024
        private const val PROGRESS_INTERVAL_MS = 100L
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val USER_AGENT = "KubeDroid/0.1 (sandbox bootstrapper)"
    }

    suspend fun fetch(
        url: String,
        expectedSha256: String,
        destName: String,
        onProgress: suspend (downloaded: Long, total: Long?) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
        val dest = File(paths.downloads, destName)
        dest.parentFile?.mkdirs()

        var existingSha: String? = null
        var existingBytes = 0L
        if (dest.exists()) {
            existingBytes = dest.length()
            existingSha = Sha256.of(dest)
            if (existingSha.equals(expectedSha256, ignoreCase = true)) {
                onProgress(existingBytes, existingBytes)
                return@withContext Result(dest, existingBytes, 0, alreadyComplete = true)
            }
        }

        var attempt = 0
        var resumedFrom = 0L
        while (true) {
            attempt++
            try {
                val outcome = transfer(
                    url = url,
                    dest = dest,
                    expectedSha256 = expectedSha256,
                    existingBytes = if (attempt == 1) existingBytes else dest.length(),
                    existingSha = if (attempt == 1) existingSha else null,
                    onProgress = onProgress,
                )
                resumedFrom = outcome
                return@withContext Result(dest, dest.length(), resumedFrom, alreadyComplete = false)
            } catch (pause: kotlinx.coroutines.CancellationException) {
                throw pause
            } catch (sum: ChecksumException) {
                throw sum // deterministic: retrying the same bytes cannot help
            } catch (io: IOException) {
                if (attempt >= 3) {
                    throw IOException(
                        "download failed after $attempt attempts: $url (${io.message})",
                        io,
                    )
                }
                // Keep the partial file; the next attempt resumes with Range.
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

/** Raised when the completed transfer does not match the pinned digest. */
class ChecksumException(message: String) : IOException(message)

/** Performs one HTTP attempt; returns the byte offset it resumed from. */
private suspend fun transfer(
    url: String,
    dest: File,
    expectedSha256: String,
    existingBytes: Long,
    existingSha: String?,
    onProgress: suspend (Long, Long?) -> Unit,
): Long {
    val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.setRequestProperty("User-Agent", USER_AGENT)
        var resumedFrom = 0L
        try {
            if (existingBytes > 0) {
                connection.setRequestProperty("Range", "bytes=$existingBytes-")
            }
            val code = connection.responseCode
            val decision = ResumePlanner.plan(existingBytes, code, expectedSha256, existingSha)
            when (decision.action) {
                ResumePlanner.Action.COMPLETE -> {
                    onProgress(existingBytes, existingBytes)
                    return 0
                }
                ResumePlanner.Action.FAIL ->
                    throw IOException("HTTP $code for $url (${decision.reason})")
                ResumePlanner.Action.RESTART -> {
                    resumedFrom = 0
                    if (dest.exists()) dest.delete()
                }
                ResumePlanner.Action.APPEND -> resumedFrom = existingBytes
            }

            val total = when {
                code == 206 -> {
                    val range = connection.getHeaderField("Content-Range")
                    range?.substringAfter('/')?.toLongOrNull()
                        ?: (existingBytes + connection.contentLengthLong.coerceAtLeast(0))
                }
                connection.contentLengthLong >= 0 -> connection.contentLengthLong
                else -> null
            }

            val seed = Sha256.Incremental()
            if (resumedFrom > 0) seed.seed(dest)
            val digestBefore = seed // continues into the write loop

            connection.inputStream.use { input ->
                FileOutputStream(dest, resumedFrom > 0).use { output ->
                    val buffer = ByteArray(BUFFER)
                    var written = resumedFrom
                    var lastEmit = 0L
                    while (true) {
                        coroutineContext.ensureActive() // pause/stop preserves the partial file
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digestBefore.update(buffer, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= PROGRESS_INTERVAL_MS || written == total) {
                            lastEmit = now
                            onProgress(written, total)
                        }
                    }
                    output.flush()
                    val actual = digestBefore.finish()
                    if (!actual.equals(expectedSha256, ignoreCase = true)) {
                        dest.delete()
                        throw ChecksumException(
                            "sha256 mismatch for $url: expected $expectedSha256, got $actual " +
                                "(partial file discarded, retry restarts the transfer)",
                        )
                    }
                    onProgress(written, written)
                }
            }
        } finally {
            connection.disconnect()
        }
        return resumedFrom
    }
}
