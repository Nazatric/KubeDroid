package ai.kubedroid.core.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Crash persistence for diagnostics (device report: "never let the app
 * die silently again").
 *
 * The global uncaught-exception handler installed in `KubeDroidApp`
 * records the full stack trace to `filesDir/last_crash.txt` BEFORE
 * delegating to the system handler. Settings → About & Diagnostics reads
 * it back (with a copy button); a `last_crash.pending` marker drives the
 * dismissible "closed unexpectedly" banner on the next launch. Dismissing
 * the banner only clears the marker — the log itself stays until the
 * next crash overwrites it.
 */
object CrashLog {
    private const val LOG_FILE = "last_crash.txt"
    private const val PENDING_FILE = "last_crash.pending"

    /** Newest log kept whole; older content is dropped on rewrite. */
    private const val MAX_CHARS = 64_000

    /** Records [error] with its thread and timestamp. Never throws. */
    fun record(context: Context, thread: Thread, error: Throwable) {
        runCatching {
            val dir = context.filesDir ?: return
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            val text = buildString {
                appendLine("time: $stamp")
                appendLine("thread: ${thread.name}")
                appendLine(error.toString())
                appendLine(error.stackTraceToString().take(MAX_CHARS))
            }
            File(dir, LOG_FILE).writeText(text)
            File(dir, PENDING_FILE).writeText(stamp)
        }
    }

    /** Full newest crash log, or null when the app never crashed. */
    fun read(context: Context): String? = runCatching {
        val dir = context.filesDir ?: return null
        File(dir, LOG_FILE).takeIf { it.isFile }?.readText()
    }.getOrNull()

    /** Crash text for the next-launch banner; null when nothing is pending. */
    fun pendingBanner(context: Context): String? = runCatching {
        val dir = context.filesDir ?: return null
        if (File(dir, PENDING_FILE).isFile) read(context) else null
    }.getOrNull()

    /** The user saw the banner; keep the log for About & Diagnostics. */
    fun dismissBanner(context: Context) {
        runCatching { File(context.filesDir, PENDING_FILE).delete() }
    }
}
