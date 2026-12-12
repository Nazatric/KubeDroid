package ai.kubedroid.core.sandbox

import java.io.File

/**
 * Real allocated-on-disk sizing for the Tools & Storage breakdown.
 *
 * `File.length()` reports LOGICAL size — sparse files inside the Shroot
 * catalog inflated the breakdown to 105 GB on a 36 GB device. This sums
 * `st_blocks * 512` from `android.system.Os.lstat` (never follows
 * symlinks) and deduplicates hardlinks by `(st_dev, st_ino)` so a file
 * linked into two places is counted once. JVM unit tests inject their own
 * [Stat] probe; the Android fallback is `lstat` only.
 */
object DiskUsage {

    /** lstat facts; [blocks] is the POSIX 512-byte unit. */
    data class Stat(
        val dev: Long,
        val ino: Long,
        val blocks: Long,
        val isDirectory: Boolean,
        val isSymbolicLink: Boolean,
    )

    /** Device probe: Os.lstat, or null where the platform stub is absent (JVM). */
    fun systemStat(file: File): Stat? = try {
        val st = android.system.Os.lstat(file.absolutePath)
        Stat(
            dev = st.st_dev,
            ino = st.st_ino,
            blocks = st.st_blocks,
            isDirectory = android.system.OsConstants.S_ISDIR(st.st_mode),
            isSymbolicLink = android.system.OsConstants.S_ISLNK(st.st_mode),
        )
    } catch (_: Throwable) {
        null
    }

    /**
     * Allocated bytes under [root]. Symlinks are skipped entirely (never
     * followed — no loops, no double count of outside targets). When the
     * probe returns null for an entry (JVM tests / unreadable node) the
     * per-file fallback is [File.length].
     */
    fun allocatedBytes(root: File, stat: (File) -> Stat? = ::systemStat): Long {
        val counted = HashSet<Pair<Long, Long>>()
        var total = 0L
        fun walk(file: File) {
            val s = stat(file)
            if (s?.isSymbolicLink == true) return
            when {
                s == null -> if (file.isFile) total += file.length()
                s.isDirectory -> total += s.blocks * 512L
                else -> if (counted.add(s.dev to s.ino)) total += s.blocks * 512L
            }
            if (file.isDirectory) {
                file.listFiles()?.forEach { child -> walk(child) }
            }
        }
        walk(root)
        return total
    }
}
