package dev.nazatric.kubedroid.gui

/** Parses Linux /proc/net/tcp{,6} rows without relying on platform networking APIs. */
object GuiPortsParser {
    fun parse(vararg tables: String, excludePort: Int? = null): List<Int> = tables
        .flatMap(::parseTable)
        .filter { it in 1..65_535 && it != excludePort }
        .distinct()
        .sorted()

    fun parseTable(table: String): List<Int> = table.lineSequence().drop(1).mapNotNull { line ->
        val columns = line.trim().split(Regex("\\s+"))
        if (columns.size < 4 || columns[3] != "0A") return@mapNotNull null
        val addressPort = columns[1].split(':')
        if (addressPort.size != 2 || !isLoopbackOrWildcard(addressPort[0])) return@mapNotNull null
        addressPort[1].toIntOrNull(16)
    }.toList()

    private fun isLoopbackOrWildcard(hex: String): Boolean = when (hex.length) {
        8 -> hex.equals("0100007F", true) || hex.equals("00000000", true)
        32 -> hex.equals("00000000000000000000000000000000", true) ||
            hex.equals("00000000000000000000000000000001", true) ||
            hex.equals("00000000000000000000000001000000", true)
        else -> false
    }
}
