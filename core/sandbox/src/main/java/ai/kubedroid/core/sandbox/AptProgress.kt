package ai.kubedroid.core.sandbox

/**
 * Determinate progress for the apt stage, parsed from real apt output.
 *
 * Strategy (pure JVM, unit tested):
 *  1. A dry run (`apt-get -s install …` with the same flags) yields the
 *     exact number of packages that will be touched — counted from the
 *     `Inst ` lines. This is the denominator, no guessing.
 *  2. The live install runs with `-q` (not `-qq`) so `Get:`/`Unpacking`/
 *     `Setting up` lines stream through the merged stdout; each line type
 *     bumps its counter and [Parser.onLine] returns a monotonic snapshot.
 */
object AptProgress {

    /** Packages selected by a dry run (`apt-get -s`). */
    fun simulateTotal(simOutput: String): Int =
        simOutput.lineSequence().count { it.startsWith("Inst ") }

    /** One progress tick: counts are clamped to the dry-run total. */
    data class Snapshot(val current: Int, val total: Int, val phase: String) {
        val fraction: Float
            get() = if (total <= 0) 0f else (current.toFloat() / total).coerceIn(0f, 1f)
    }

    /** Live parser; feed it output lines in order as they stream. */
    class Parser(private val total: Int) {
        private var fetched = 0
        private var unpacked = 0
        private var configured = 0

        /** Returns a snapshot for apt progress lines, null for anything else. */
        fun onLine(line: String): Snapshot? {
            when {
                line.startsWith("Get:") -> fetched++
                line.startsWith("Unpacking ") -> unpacked++
                line.startsWith("Setting up ") -> configured++
                else -> return null
            }
            if (total <= 0) return null
            // Monotonic: phases overlap (everything unpacks, then configs),
            // so the high-water mark never moves the bar backwards.
            val current = minOf(maxOf(fetched, unpacked, configured), total)
            val phase = when {
                configured > 0 -> "configuring"
                unpacked > 0 -> "unpacking"
                else -> "downloading"
            }
            return Snapshot(current, total, phase)
        }
    }
}
