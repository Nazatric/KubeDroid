package ai.kubedroid.core.terminal

/**
 * Finds tappable URLs in terminal output for the "Open Login URL" chip
 * (OAuth device flows print a URL as plain text; OSC 8 hyperlinks are
 * read from the cell instead — see `TerminalCell.hyperlinkUrl`).
 *
 * Detection is intentionally conservative: schemes `http(s)://` or a
 * leading `www.`, terminated at whitespace/quotes/closing brackets, with
 * trailing sentence punctuation trimmed so `…code=abc.` doesn't carry the
 * dot into the browser.
 */
object UrlDetector {

    private val URL_REGEX = Regex(
        "(?i)(?:https?://|www\\.)[-\\w.+%@:]+(?:/[^\\s<>\"'\\[\\](){}]*)?",
    )

    /** The last URL visible in [text], or `null`. */
    fun findLast(text: String): String? {
        val matches = URL_REGEX.findAll(text)
        val last = matches.lastOrNull() ?: return null
        return normalize(last.value)
    }

    /**
     * Match ranges with their normalized URLs — the char-offset pairs a
     * tapped column is mapped through (see `TerminalEmulator.urlAt`).
     */
    fun findRanges(text: String): List<Pair<IntRange, String>> =
        URL_REGEX.findAll(text).map { it.range to normalize(it.value) }.toList()

    /** All distinct URLs in [text], in order of appearance. */
    fun findAll(text: String): List<String> =
        URL_REGEX.findAll(text).map { normalize(it.value) }.distinct().toList()

    /**
     * True for URLs that look like an auth hand-off (device flow, OAuth
     * callback, login page) — gates the floating "Open Login URL" chip.
     */
    fun isAuthUrl(url: String): Boolean {
        val lowered = url.lowercase()
        return listOf("auth", "oauth", "login", "device", "code=", "token", "sso")
            .any { lowered.contains(it) }
    }

    private fun normalize(raw: String): String {
        var url = raw.trimEnd('.', ',', ';', ':', '!', '?', '\'', '"')
        if (url.startsWith("www.", ignoreCase = true)) url = "https://$url"
        return url
    }
}
