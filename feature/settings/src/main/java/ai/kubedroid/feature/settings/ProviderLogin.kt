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
 * Host-side login script for a provider: start the flow, stream its
 * URL/code to the UI, and poll until it reports success (72 x 5s ≈ 6
 * minutes). P0-6 ships real flows for all five account rows:
 *  - `anthropic` / `opencode`: installed engine CLIs (Phase C1).
 *  - `github`: the documented OAuth DEVICE flow over curl (client id
 *    is GitHub CLI's public embedded app id — cli/cli
 *    internal/authflow/flow.go) — no CLI needed.
 *  - `openai`: `codex login --device-auth`, installing the official
 *    `@openai/codex` from npm on first use (registry reachable).
 *  - `gemini`: `agy login --no-browser` when the Antigravity CLI is
 *    present, otherwise an honest LOGIN_FAIL (no fabricated endpoints).
 *
 * Providers arrive both as bare ids (`"anthropic"`) and as vault keys
 * (`"anthropic_api_key"`) — normalized here so the settings dialog and
 * the account rows share one table. Dollar signs inside the scripts are
 * written as `${'$'}…` so the Kotlin raw strings stay interpolation-safe.
 */
fun loginScript(provider: String): String? {
    val id = when {
        provider.startsWith("anthropic") -> "anthropic"
        provider.startsWith("opencode") -> "opencode"
        provider.startsWith("gemini") || provider.startsWith("google") -> "gemini"
        provider.startsWith("github") -> "github"
        provider.startsWith("openai") -> "openai"
        else -> provider
    }
    return when (id) {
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
    // P0-6: GitHub OAuth device flow — pure curl, endpoints and client id
    // taken from GitHub's documented device flow (gh CLI ships the same
    // public client id embedded in its source).
    "github" -> """
        RESP=$(curl -sS -X POST https://github.com/login/device/code -H 'Accept: application/json' -d 'client_id=178c6fc778ccc68e1d6a' -d 'scope=repo%20read:org')
        DEVICE_CODE=$(printf '%s' "${'$'}RESP" | jq -r '.device_code // empty')
        USER_CODE=$(printf '%s' "${'$'}RESP" | jq -r '.user_code // empty')
        VERIFY=$(printf '%s' "${'$'}RESP" | jq -r '.verification_uri // "https://github.com/login/device"')
        if [ -z "${'$'}DEVICE_CODE" ] || [ -z "${'$'}USER_CODE" ]; then
          echo LOGIN_FAIL
          exit 1
        fi
        echo "URL=${'$'}VERIFY"
        echo "CODE=${'$'}USER_CODE"
        seq 1 72 | while read i; do
          TR=$(curl -sS -X POST https://github.com/login/oauth/access_token -H 'Accept: application/json' -d 'client_id=178c6fc778ccc68e1d6a' -d "device_code=${'$'}DEVICE_CODE")
          ACCESS=$(printf '%s' "${'$'}TR" | jq -r '.access_token // empty')
          if [ -n "${'$'}ACCESS" ]; then echo LOGIN_OK; exit 0; fi
          ERR=$(printf '%s' "${'$'}TR" | jq -r '.error // empty')
          if [ "${'$'}ERR" = "expired_token" ] || [ "${'$'}ERR" = "access_denied" ]; then echo LOGIN_FAIL; exit 1; fi
          sleep 5
        done
        TR=$(curl -sS -X POST https://github.com/login/oauth/access_token -H 'Accept: application/json' -d 'client_id=178c6fc778ccc68e1d6a' -d "device_code=${'$'}DEVICE_CODE")
        if [ -n "$(printf '%s' "${'$'}TR" | jq -r '.access_token // empty')" ]; then echo LOGIN_OK; exit 0; fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    // P0-6: OpenAI — codex device auth; npm registry hosts the official
    // @openai/codex package, installed on first use inside the sandbox.
    "openai" -> """
        if ! command -v codex >/dev/null 2>&1; then
          npm install -g @openai/codex@0.177.3 --no-fund --no-audit --loglevel=error >/dev/null 2>&1
        fi
        if ! command -v codex >/dev/null 2>&1; then
          echo LOGIN_FAIL
          exit 1
        fi
        codex login --device-auth 2>&1 | tee /tmp/kd_login.out &
        seq 1 72 | while read i; do
          grep -o 'https://[^ "]*' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/URL=/'
          grep -oE '[A-Za-z0-9]{4}-[A-Za-z0-9]{4}' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/CODE=/'
          if [ -f /root/.codex/auth.json ]; then echo LOGIN_OK; exit 0; fi
          sleep 5
        done
        if [ -f /root/.codex/auth.json ]; then echo LOGIN_OK; exit 0; fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    // P0-6: Google / Antigravity — real CLI flow when the binary ships;
    // an honest LOGIN_FAIL otherwise (no fabricated endpoints).
    "gemini" -> """
        if ! command -v agy >/dev/null 2>&1; then
          echo LOGIN_FAIL
          exit 1
        fi
        agy login --no-browser 2>&1 | tee /tmp/kd_login.out &
        seq 1 72 | while read i; do
          grep -o 'https://[^ "]*' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/URL=/'
          grep -i 'code[ :]' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/CODE=/'
          if agy login --status >/dev/null 2>&1; then echo LOGIN_OK; exit 0; fi
          sleep 5
        done
        if agy login --status >/dev/null 2>&1; then echo LOGIN_OK; exit 0; fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    else -> null
    }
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
