package ai.kubedroid.core.common

/**
 * Byte formatting shared by the pre-flight report, the future storage
 * inspector and the bootstrap progress UI. Pure JVM logic so it stays unit
 * testable without an Android runtime.
 */
object Format {
    private const val KB = 1024L
    private const val MB = KB * 1024
    private const val GB = MB * 1024
    private const val TB = GB * 1024

    fun bytes(value: Long): String = when {
        value < 0 -> "unknown"
        value < KB -> "$value B"
        value < MB -> "${decimal(value, KB)} KB"
        value < GB -> "${decimal(value, MB)} MB"
        value < TB -> "${decimal(value, GB)} GB"
        else -> "${decimal(value, TB)} TB"
    }

    /** "8.4 MB/s", "850 KB/s", "42 B/s" — transfer-rate readouts. */
    fun rate(bytesPerSecond: Long): String = when {
        bytesPerSecond < 0 -> "unknown"
        bytesPerSecond < KB -> "$bytesPerSecond B/s"
        bytesPerSecond < MB -> "${decimal(bytesPerSecond, KB)} KB/s"
        bytesPerSecond < GB -> "${decimal(bytesPerSecond, MB)} MB/s"
        else -> "${decimal(bytesPerSecond, GB)} GB/s"
    }

    /**
     * "07:05", "105:03" — MM:SS stage timer for the bootstrap progress
     * block. Minutes are not capped at 59 (a slow toolset stage may run
     * past an hour); locale-free padding, no String.format.
     */
    fun clock(millis: Long): String {
        val totalSeconds = millis.coerceAtLeast(0L) / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        val minuteText = if (minutes < 10) "0$minutes" else minutes.toString()
        val secondText = if (seconds < 10) "0$seconds" else seconds.toString()
        return "$minuteText:$secondText"
    }

    /** "3d 4h", "12m 30s", "45s" — for uptime readouts. */
    fun duration(millis: Long): String {
        if (millis < 0) return "unknown"
        val totalSeconds = millis / 1000
        val days = totalSeconds / 86_400
        val hours = (totalSeconds % 86_400) / 3_600
        val minutes = (totalSeconds % 3_600) / 60
        val seconds = totalSeconds % 60
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    private fun decimal(value: Long, unit: Long): String {
        val tenths = (value * 10 + unit / 2) / unit
        val whole = tenths / 10
        val frac = tenths % 10
        return if (frac == 0L) whole.toString() else "$whole.$frac"
    }
}
