package dev.nazatric.kubedroid.core.terminal

import java.net.URI

object OAuthUrlDetector {
    private val urlPattern = Regex("https?://[^\\s\\u001b<>\\\"']+", RegexOption.IGNORE_CASE)
    private val allowedHosts = setOf(
        "accounts.google.com", "github.com", "www.github.com", "auth.openai.com",
        "platform.openai.com", "console.anthropic.com", "claude.ai", "login.microsoftonline.com",
    )

    fun detect(text: String): String? {
        val sanitized = text.replace(Regex("\\u001B\\[[0-?]*[ -/]*[@-~]"), "")
        return urlPattern.findAll(sanitized).map { it.value.trimEnd('.', ',', ')', ']', '}') }
            .firstOrNull { candidate ->
                runCatching {
                    val uri = URI(candidate)
                    uri.scheme == "https" && uri.host?.lowercase() in allowedHosts &&
                        (uri.path.orEmpty().contains("/device", true) || uri.path.orEmpty().contains("/oauth", true) ||
                            uri.path.orEmpty().contains("/login", true) || uri.path.orEmpty().contains("/authorize", true))
                }.getOrDefault(false)
            }
    }
}
