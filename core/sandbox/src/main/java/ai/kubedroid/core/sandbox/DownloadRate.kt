package ai.kubedroid.core.sandbox

/**
 * Smoothed transfer-rate meter for bootstrap downloads. Progress callbacks
 * arrive roughly every 100 ms; a plain per-callback division is jumpy, so
 * the rate is computed over a short anchored window instead.
 *
 * Pure JVM: the caller supplies timestamps, which keeps it unit testable
 * without sleeping.
 */
class DownloadRate(private val windowMs: Long = 500) {

    private var anchorBytes = -1L
    private var anchorAt = 0L

    /**
     * Samples [bytes] at [nowMs] and returns the smoothed bytes-per-second
     * rate, or null while the window is still filling (and after a download
     * restart, where the byte counter regresses below the anchor).
     */
    fun sample(bytes: Long, nowMs: Long): Long? {
        if (anchorBytes < 0 || bytes < anchorBytes || nowMs < anchorAt) {
            anchorBytes = bytes
            anchorAt = nowMs
            return null
        }
        val elapsed = nowMs - anchorAt
        if (elapsed < windowMs) return null
        val rate = (bytes - anchorBytes) * 1000 / elapsed
        anchorBytes = bytes
        anchorAt = nowMs
        return rate
    }
}
