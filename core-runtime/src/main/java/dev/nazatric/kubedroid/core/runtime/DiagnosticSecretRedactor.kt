package dev.nazatric.kubedroid.core.runtime

/** Small, dependency-free scrubber for values that must never enter diagnostic logs. */
object DiagnosticSecretRedactor {
    private val assignments = Regex(
        "(?i)([\\\"']?(?:authorization|proxy-authorization|api[_-]?key|access[_-]?token|refresh[_-]?token|token|secret|password|passwd|vnc[_-]?pass(?:word)?)[\\\"']?\\s*[:=]\\s*[\\\"']?)(?:bearer\\s+)?([^\\s,;\\\"'}]+)",
    )
    private val bearer = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+")
    private val githubToken = Regex("\\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b")
    private val providerToken = Regex("\\b(?:sk-(?:proj-)?[A-Za-z0-9_-]{20,}|AIza[0-9A-Za-z_-]{30,}|xox[baprs]-[A-Za-z0-9-]{20,}|glpat-[A-Za-z0-9_-]{20,}|AKIA[0-9A-Z]{16})\\b")
    private val urlCredentials = Regex("(?i)(https?://)[^\\s/@:]+:[^\\s/@]+@")

    fun redact(value: String): String = value
        .replace(assignments, "${'$'}1[redacted]")
        .replace(bearer, "Bearer [redacted]")
        .replace(githubToken, "[redacted]")
        .replace(providerToken, "[redacted]")
        .replace(urlCredentials, "${'$'}1[redacted]@")
}
