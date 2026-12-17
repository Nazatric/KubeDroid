package dev.nazatric.kubedroid.core.terminal

/** ARGB values used by the emulator and exposed separately from Compose UI. */
data class TerminalColorScheme(
    val ansiColors: IntArray,
    val foreground: Int,
    val background: Int,
) {
    override fun equals(other: Any?): Boolean = other is TerminalColorScheme &&
        ansiColors.contentEquals(other.ansiColors) && foreground == other.foreground && background == other.background

    override fun hashCode(): Int = 31 * (31 * ansiColors.contentHashCode() + foreground) + background
}

object TerminalColorSchemes {
    val dark = TerminalColorScheme(
        ansiColors = intArrayOf(
            0xFF1E293B.toInt(), 0xFFEF4444.toInt(), 0xFF22C55E.toInt(), 0xFFF59E0B.toInt(),
            0xFF3B82F6.toInt(), 0xFFA855F7.toInt(), 0xFF38BDF8.toInt(), 0xFFCBD5E1.toInt(),
            0xFF64748B.toInt(), 0xFFF87171.toInt(), 0xFF4ADE80.toInt(), 0xFFFBBF24.toInt(),
            0xFF60A5FA.toInt(), 0xFFC084FC.toInt(), 0xFF7DD3FC.toInt(), 0xFFF8FAFC.toInt(),
        ),
        foreground = 0xFFF1F5F9.toInt(),
        background = 0xFF0D0F12.toInt(),
    )

    val light = TerminalColorScheme(
        ansiColors = intArrayOf(
            0xFF0F172A.toInt(), 0xFFDC2626.toInt(), 0xFF15803D.toInt(), 0xFFB45309.toInt(),
            0xFF1D4ED8.toInt(), 0xFF7E22CE.toInt(), 0xFF0369A1.toInt(), 0xFF334155.toInt(),
            0xFF475569.toInt(), 0xFFB91C1C.toInt(), 0xFF166534.toInt(), 0xFF92400E.toInt(),
            0xFF1E40AF.toInt(), 0xFF6B21A8.toInt(), 0xFF075985.toInt(), 0xFF0F172A.toInt(),
        ),
        foreground = 0xFF0F172A.toInt(),
        background = 0xFFF6F7F9.toInt(),
    )

    fun forTheme(darkTheme: Boolean): TerminalColorScheme = if (darkTheme) dark else light
}

fun contrastRatio(foreground: Int, background: Int): Double {
    val first = relativeLuminance(foreground)
    val second = relativeLuminance(background)
    val lighter = maxOf(first, second)
    val darker = minOf(first, second)
    return (lighter + 0.05) / (darker + 0.05)
}

private fun relativeLuminance(color: Int): Double {
    fun channel(shift: Int): Double {
        val value = ((color ushr shift) and 0xFF) / 255.0
        return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}
