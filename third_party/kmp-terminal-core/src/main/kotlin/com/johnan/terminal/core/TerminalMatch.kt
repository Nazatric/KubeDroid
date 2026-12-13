package com.johnan.terminal.core

/**
 * Text match coordinate boundaries within the terminal buffer (0-indexed).
 */
data class TerminalMatch(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int,
)

/**
 * Options controlling find-in-terminal search matching behavior.
 */
data class SearchOptions(
    val ignoreCase: Boolean = true,
    val useRegex: Boolean = false,
    val wholeWord: Boolean = false,
)

/**
 * Validates a regex search pattern, returning `null` if valid or an error message if compilation fails.
 */
fun validateSearchRegex(pattern: String): String? {
    if (pattern.isEmpty()) return null
    return try {
        Regex(pattern)
        null
    } catch (e: Exception) {
        e.message ?: "Invalid regular expression"
    }
}
