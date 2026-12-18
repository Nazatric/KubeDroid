package dev.nazatric.kubedroid.gui

import java.net.URI

/** Accepts only explicit HTTP URLs addressed to this device's loopback interface. */
object LocalWebPreviewSecurity {
    fun normalizeUrl(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return null
        val shorthand = when {
            trimmed.matches(Regex("[0-9]{1,5}")) -> "http://127.0.0.1:$trimmed"
            trimmed.matches(Regex(":[0-9]{1,5}")) -> "http://127.0.0.1${trimmed}"
            else -> trimmed
        }
        val uri = runCatching { URI(shorthand) }.getOrNull() ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true) || uri.rawUserInfo != null || uri.rawAuthority == null) return null
        val host = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]") ?: return null
        if (host !in LOOPBACK_HOSTS || uri.port !in 1..65_535) return null
        if (uri.rawFragment != null) return null
        return runCatching { uri.toASCIIString() }.getOrNull()
    }

    fun isAllowedUrl(url: String): Boolean = normalizeUrl(url) != null

    private val LOOPBACK_HOSTS = setOf("127.0.0.1", "localhost", "::1")
}
