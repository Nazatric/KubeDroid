package ai.kubedroid.core.sandbox

/**
 * Kernel gate for the container engine, evaluated against `uname -r`
 * (and later `shroot --probe` as the runtime confirmation, milestone M2).
 *
 * Shroot's documented floor is Linux 5.15 — see docs/RESEARCH.md §2a.
 * Anything below that falls back to PRoot.
 */
data class KernelVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<KernelVersion> {
    override fun compareTo(other: KernelVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString(): String = if (patch == 0) "$major.$minor" else "$major.$minor.$patch"

    companion object {
        /** Parses leading digits of a release string such as "5.15.0-1024-gki" or "6.8.0-android15". */
        fun parse(release: String): KernelVersion? {
            val major = release.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
            val rest = release.dropWhile { it.isDigit() }.dropWhile { it == '.' }
            val minor = rest.takeWhile { it.isDigit() }.toIntOrNull() ?: return null
            val rest2 = rest.dropWhile { it.isDigit() }.dropWhile { it == '.' }
            val patch = rest2.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            return KernelVersion(major, minor, patch)
        }
    }
}

enum class EngineChoice { SHROOT, PROOT }

object KernelSupport {
    val SHROOT_FLOOR = KernelVersion(5, 15, 0)

    fun engineFor(release: String): EngineChoice {
        val version = KernelVersion.parse(release) ?: return EngineChoice.PROOT
        return if (version >= SHROOT_FLOOR) EngineChoice.SHROOT else EngineChoice.PROOT
    }

    fun explanation(release: String): String {
        val version = KernelVersion.parse(release)
        return when {
            version == null ->
                "Kernel release \"$release\" is not parseable; the PRoot fallback will be used."
            engineFor(release) == EngineChoice.SHROOT ->
                "Kernel $version satisfies the Shroot requirement (5.15+)."
            else ->
                "Kernel $version is below 5.15; the PRoot fallback will be used."
        }
    }
}
