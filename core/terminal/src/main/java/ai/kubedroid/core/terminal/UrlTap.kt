package ai.kubedroid.core.terminal

import com.johnan.terminal.core.TerminalEmulator

/**
 * Tap-to-open URL resolution on the live screen (Stage 2): OSC 8 cell
 * hyperlinks first, then printed text through [UrlDetector] with exact
 * column mapping (wide glyphs and their spacers count as one match).
 */
fun TerminalEmulator.urlAt(row: Int, col: Int): String? {
    val cells = screenState.value.rows.getOrNull(row) ?: return null
    val direct = cells.getOrNull(col)
    if (direct != null && direct.isWideSpacer && col > 0) {
        cells[col - 1].hyperlinkUrl?.let { return it }
    }
    direct?.hyperlinkUrl?.let { return it }
    val starts = IntArray(cells.size)
    val text = buildString {
        cells.forEachIndexed { index, cell ->
            starts[index] = length
            if (!cell.isWideSpacer) append(cell.glyphString())
        }
    }
    val position = starts.getOrNull(col) ?: return null
    return UrlDetector.findRanges(text)
        .firstOrNull { position in it.first }
        ?.second
}

/**
 * Newest auth-looking URL on the visible screen — gates the floating
 * "Open Login URL" / "Paste Code" chip for device-flow logins.
 */
fun TerminalEmulator.authUrlInScreen(): String? {
    val rows = screenState.value.rows
    for (index in rows.indices.reversed()) {
        val text = buildString {
            rows[index].forEach { cell -> if (!cell.isWideSpacer) append(cell.glyphString()) }
        }
        UrlDetector.findAll(text).firstOrNull { UrlDetector.isAuthUrl(it) }?.let { return it }
    }
    return null
}
