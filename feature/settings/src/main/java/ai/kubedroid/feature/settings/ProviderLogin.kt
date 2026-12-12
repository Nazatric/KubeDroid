package ai.kubedroid.feature.settings

/**
 * Phase C1 — browser / device-code account login inside the sandbox.
 *
 * The engine CLI (`claude auth login`, `opencode auth login`) prints a
 * URL (and sometimes a paste-code) and then polls until the browser
 * flow completes. The host script streams `URL=` / `CODE=` lines while
 * polling `auth status`; these helpers parse that stream into UI state.
 * Pure — unit tested.
 */
data class LoginUpdate(
    val url: String? = null,
    val code: String? = null,
    val ok: Boolean? = null,
)

/**
 * Parses one streamed login line:
 * - `URL=https://…` -> the browser link
 * - `CODE=ABC123`   -> the paste code (device-code flows)
 * - `LOGIN_OK` / `LOGIN_FAIL` -> terminal status
 * Returns null for unrelated lines.
 */
fun parseLoginLine(line: String): LoginUpdate? {
    val trimmed = line.trim()
    if (trimmed == "LOGIN_OK") return LoginUpdate(ok = true)
    if (trimmed == "LOGIN_FAIL") return LoginUpdate(ok = false)
    trimmed.substringAfter("URL=", missingDelimiterValue = "").let { rest ->
        if (rest.isNotEmpty() && rest != trimmed) {
            val url = rest.trim().substringBefore(' ')
            if (url.startsWith("http")) return LoginUpdate(url = url)
        }
    }
    trimmed.substringAfter("CODE=", missingDelimiterValue = "").let { rest ->
        if (rest.isNotEmpty() && rest != trimmed) {
            val code = rest.trim().substringBefore(' ')
            if (code.isNotBlank()) return LoginUpdate(code = code)
        }
    }
    return null
}

/**
 * Host-side login script for an installed engine CLI: start the login
 * in the background, stream its URL/code to the UI, and poll
 * `auth status` until it reports success (72 x 5s ≈ 6 minutes).
 * No `$` characters — safe inside a Kotlin raw string.
 *
 * Returns null for providers whose CLI is not part of this sandbox
 * build (Codex / Antigravity / Copilot ship no binary yet — the UI
 * shows the API-key path instead of a dead button).
 */
fun loginScript(provider: String): String? = when (provider) {
    "anthropic" -> """
        claude auth login 2>&1 | tee /tmp/kd_login.out &
        seq 1 72 | while read i; do
          grep -o 'https://[^ "'"'"']*' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/URL=/'
          grep -i 'code[ :]' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/CODE=/'
          if claude auth status >/dev/null 2>&1; then echo LOGIN_OK; exit 0; fi
          sleep 5
        done
        if claude auth status >/dev/null 2>&1; then echo LOGIN_OK; exit 0; fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    "opencode" -> """
        opencode auth login 2>&1 | tee /tmp/kd_login.out &
        seq 1 72 | while read i; do
          grep -o 'https://[^ "'"'"']*' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/URL=/'
          if opencode auth list >/dev/null 2>&1; then echo LOGIN_OK; exit 0; fi
          sleep 5
        done
        if opencode auth list >/dev/null 2>&1; then echo LOGIN_OK; exit 0; fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    else -> null
}

/** UI state of one running account login. */
enum class LoginStatus { WAITING, OK, FAILED }

data class ProviderLoginState(
    val provider: String,
    val url: String? = null,
    val code: String? = null,
    val status: LoginStatus = LoginStatus.WAITING,
    val detail: String? = null,
)
