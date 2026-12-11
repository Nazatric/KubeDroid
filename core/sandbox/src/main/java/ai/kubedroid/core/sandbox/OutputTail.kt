package ai.kubedroid.core.sandbox

/**
 * Rolling failure diagnostics: the LAST lines of a command's output, not
 * the first. Real-device M4 failures (npm exit 1 with an empty message)
 * were unreadable because errors were captured head-first (the capture
 * buffer stops at32 KB, long before the interesting end) and stderr was
 * dropped.
 *
 * [render] is the pure helper; [Ring] is the live collector that stage
 * runners feed line-by-line so the tail is exact no matter how much
 * output overflowed the capture buffer.
 */
object OutputTail {

    /** Number of non-empty lines kept for diagnostics. */
    const val LIMIT = 15

    /**
     * Last [limit] non-empty lines of [text], trimmed and joined with \n.
     * Blank lines are skipped (they carry no signal but would evict real
     * content from a small tail); output shorter than [limit] is returned
     * whole.
     */
    fun render(text: String, limit: Int = LIMIT): String =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
            .takeLast(limit)
            .joinToString("\n")

    /** Live rolling collector: O(1) per line, exact last-[limit] view. */
    class Ring(private val limit: Int = LIMIT) {
        private val lines = ArrayDeque<String>()

        /** Offers one raw output line; blank lines are ignored. */
        fun offer(rawLine: String) {
            val line = rawLine.trim()
            if (line.isEmpty()) return
            lines.addLast(line.take(240))
            while (lines.size > limit) lines.removeFirst()
        }

        /** The collected tail, oldest retained line first. */
        fun render(): String = lines.joinToString("\n")
    }
}
