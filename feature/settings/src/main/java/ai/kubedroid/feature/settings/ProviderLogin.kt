package ai.kubedroid.feature.settings

/**
 * Phase C1 — browser / device-code account login inside the sandbox.
 *
 * The engine CLI (`claude auth login --print`, `opencode auth login`)
 * prints a URL (and sometimes a paste-code) and then polls until the
 * browser flow completes. The host script streams `URL=` / `CODE=` lines
 * while polling the CREDENTIAL FILE (P1.4 — never the CLI's exit code:
 * `opencode auth list` exits 0 with ZERO accounts, which produced a fake
 * "Connected" on the device); these helpers parse that stream into UI
 * state. Pure — unit tested.
 */
data class LoginUpdate(
    val url: String? = null,
    val code: String? = null,
    val ok: Boolean? = null,
    /** `DETAIL=…` — honest failure reason (e.g. missing CLI). */
    val detail: String? = null,
    /** `ACCESS_TOKEN=…` — GitHub device flow; persisted to the vault. */
    val token: String? = null,
)

/**
 * P1.4 — strict authorization-code grammar (device `Code: Paste` bug:
 * `substringBefore(' ')` on a claude copy-paste hint yielded the word
 * "Paste"). A code must look like a code:
 *  - `ABCD-1234` style: `[A-Z0-9]{4,}-[A-Z0-9]{4,}` (GitHub `1234-5678`,
 *    Google `ABCD-EFGH`, codex `ab12-cd34` uppercased by the grep), or
 *  - a bare token of `>= 6` `[A-Z0-9]` chars that CONTAINS a digit —
 *    "PASTE", "CODE", "LOGIN", "TOKEN" all fail this.
 * Returns the validated code, or null.
 */
fun deviceCode(raw: String): String? {
    val candidate = raw.trim().substringBefore(' ').trimEnd(',', '.', ';')
    if (candidate.isEmpty()) return null
    if (HYPHEN_CODE.matches(candidate)) return candidate
    if (BARE_CODE.matches(candidate) && candidate.any { it.isDigit() }) return candidate
    return null
}

private val HYPHEN_CODE = Regex("""[A-Z0-9]{4,}-[A-Z0-9]{4,}""")
private val BARE_CODE = Regex("""[A-Z0-9]{6,}""")
private val URL_CODE_PARAM = Regex("""[?&](?:user_code|code)=([A-Za-z0-9._~-]+)""")

/**
 * Parses one streamed login line:
 * - `URL=https://…`        -> the browser link; a `code=`/`user_code=`
 *   query param is ALSO extracted as the paste code (SignInOutputReader
 *   pattern — the URL is authoritative, no terminal guessing).
 * - `CODE=ABCD-1234`       -> validated by [deviceCode]; anything that
 *   is not a real code ("Paste") is DROPPED, never shown.
 * - `ACCESS_TOKEN=ghp_…`   -> GitHub token, persisted by the caller.
 * - `DETAIL=…`             -> honest failure reason.
 * - `LOGIN_OK` / `LOGIN_FAIL` -> terminal status.
 * Returns null for unrelated lines.
 */
fun parseLoginLine(line: String): LoginUpdate? {
    val trimmed = line.trim()
    if (trimmed == "LOGIN_OK") return LoginUpdate(ok = true)
    if (trimmed == "LOGIN_FAIL") return LoginUpdate(ok = false)
    trimmed.substringAfter("ACCESS_TOKEN=", missingDelimiterValue = "").let { rest ->
        if (rest.isNotEmpty() && rest != trimmed) {
            val token = rest.trim().substringBefore(' ')
            if (token.startsWith("gh")) return LoginUpdate(token = token)
        }
    }
    trimmed.substringAfter("DETAIL=", missingDelimiterValue = "").let { rest ->
        if (rest.isNotEmpty() && rest != trimmed) {
            return LoginUpdate(detail = rest.trim())
        }
    }
    trimmed.substringAfter("URL=", missingDelimiterValue = "").let { rest ->
        if (rest.isNotEmpty() && rest != trimmed) {
            val url = rest.trim().substringBefore(' ')
            if (url.startsWith("http")) {
                val fromQuery = URL_CODE_PARAM.find(url)?.groupValues?.get(1)
                val code = fromQuery?.let { deviceCode(it) }
                return LoginUpdate(url = url, code = code)
            }
        }
    }
    trimmed.substringAfter("CODE=", missingDelimiterValue = "").let { rest ->
        if (rest.isNotEmpty() && rest != trimmed) {
            val code = deviceCode(rest) ?: return null // P1.4: drop "Paste"
            return LoginUpdate(code = code)
        }
    }
    return null
}

/** Provider id normalization — shared by scripts and sign-out. */
fun loginProviderId(provider: String): String = when {
    provider.startsWith("anthropic") -> "anthropic"
    provider.startsWith("opencode") -> "opencode"
    provider.startsWith("gemini") || provider.startsWith("google") -> "gemini"
    provider.startsWith("github") -> "github"
    provider.startsWith("openai") -> "openai"
    else -> provider
}

/**
 * Host-side login script for a provider: start the flow, stream its
 * URL/code to the UI, and poll until the CREDENTIAL FILE proves success
 * (72 x 5s ≈ 6 minutes). P1.4 hard rules baked into every flow:
 *  - success gate = real credentials on disk (`jq keys|length>0` for
 *    opencode, `-s` file for claude/codex/agy) — never a bare exit 0;
 *  - code greps use the strict hyphenated grammar only;
 *  - claude runs with `--print` (no interactive paste hint to miscopy);
 *  - `agy` reads its pasted code from a FIFO, fed by the card's Submit;
 *  - GitHub echoes `ACCESS_TOKEN=` so the host persists it to the vault.
 * Dollar signs inside the scripts are written as `${'$'}…` so the Kotlin
 * raw strings stay interpolation-safe.
 */
fun loginScript(provider: String): String? {
    val id = loginProviderId(provider)
    return when (id) {
    "anthropic" -> """
        rm -f /tmp/kd_login.out
        claude auth login --print > /tmp/kd_login.out 2>&1 &
        seq 1 72 | while read i; do
          grep -o 'https://[^ "'\'']*' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/URL=/'
          grep -oE '\b[A-Z0-9]{4,}-[A-Z0-9]{4,}\b' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/CODE=/'
          if [ -s /root/.claude/.credentials.json ]; then echo LOGIN_OK; exit 0; fi
          sleep 5
        done
        if [ -s /root/.claude/.credentials.json ]; then echo LOGIN_OK; exit 0; fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    "opencode" -> """
        rm -f /tmp/kd_login.out
        opencode auth login > /tmp/kd_login.out 2>&1 &
        seq 1 72 | while read i; do
          grep -o 'https://[^ "'\'']*' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/URL=/'
          grep -oE '\b[A-Z0-9]{4,}-[A-Z0-9]{4,}\b' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/CODE=/'
          if [ -s /root/.local/share/opencode/auth.json ] && jq -e 'keys | length > 0' /root/.local/share/opencode/auth.json >/dev/null 2>&1; then
            echo LOGIN_OK
            exit 0
          fi
          sleep 5
        done
        if [ -s /root/.local/share/opencode/auth.json ] && jq -e 'keys | length > 0' /root/.local/share/opencode/auth.json >/dev/null 2>&1; then
          echo LOGIN_OK
          exit 0
        fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    // P0-6: GitHub OAuth device flow — pure curl, endpoints and client id
    // taken from GitHub's documented device flow (gh CLI ships the same
    // public client id embedded in its source). P1.4: the ACCESS token is
    // echoed so the host persists it (GITHUB_TOKEN env follows).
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
          if [ -n "${'$'}ACCESS" ]; then
            echo "ACCESS_TOKEN=${'$'}ACCESS"
            echo LOGIN_OK
            exit 0
          fi
          ERR=$(printf '%s' "${'$'}TR" | jq -r '.error // empty')
          if [ "${'$'}ERR" = "expired_token" ] || [ "${'$'}ERR" = "access_denied" ]; then echo LOGIN_FAIL; exit 1; fi
          sleep 5
        done
        TR=$(curl -sS -X POST https://github.com/login/oauth/access_token -H 'Accept: application/json' -d 'client_id=178c6fc778ccc68e1d6a' -d "device_code=${'$'}DEVICE_CODE")
        ACCESS=$(printf '%s' "${'$'}TR" | jq -r '.access_token // empty')
        if [ -n "${'$'}ACCESS" ]; then
          echo "ACCESS_TOKEN=${'$'}ACCESS"
          echo LOGIN_OK
          exit 0
        fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    // P0-6: OpenAI — codex device auth; npm registry hosts the official
    // @openai/codex package, installed on first use inside the sandbox.
    // P1.4: success = credentials file non-empty (not the exit code).
    "openai" -> """
        if ! command -v codex >/dev/null 2>&1; then
          npm install -g @openai/codex@0.177.3 --no-fund --no-audit --loglevel=error >/dev/null 2>&1
        fi
        if ! command -v codex >/dev/null 2>&1; then
          echo "DETAIL=codex CLI could not be installed"
          echo LOGIN_FAIL
          exit 1
        fi
        rm -f /tmp/kd_login.out
        codex login --device-auth > /tmp/kd_login.out 2>&1 &
        seq 1 72 | while read i; do
          grep -o 'https://[^ "]*' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/URL=/'
          grep -oE '\b[A-Z0-9]{4,}-[A-Z0-9]{4,}\b' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/CODE=/'
          if [ -s /root/.codex/auth.json ]; then echo LOGIN_OK; exit 0; fi
          sleep 5
        done
        if [ -s /root/.codex/auth.json ]; then echo LOGIN_OK; exit 0; fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    // P0-6/P1.4: Google / Antigravity — real CLI flow when the binary
    // ships; honest LOGIN_FAIL with DETAIL otherwise. The pasted code
    // arrives on a FIFO (mkfifo + writer held open) fed by the card's
    // Paste-authorization-code Submit → live child stdin.
    "gemini" -> """
        if ! command -v agy >/dev/null 2>&1; then
          echo "DETAIL=agy (Antigravity CLI) is not installed"
          echo LOGIN_FAIL
          exit 1
        fi
        rm -f /tmp/kd_login_in /tmp/kd_login.out
        mkfifo /tmp/kd_login_in
        sleep 350 > /tmp/kd_login_in &
        WRITER=${'$'}!
        agy login --no-browser < /tmp/kd_login_in > /tmp/kd_login.out 2>&1 &
        seq 1 66 | while read i; do
          grep -o 'https://[^ "]*' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/URL=/'
          grep -oE '\b[A-Z0-9]{4,}-[A-Z0-9]{4,}\b' /tmp/kd_login.out 2>/dev/null | head -1 | sed 's/^/CODE=/'
          if agy login --status >/dev/null 2>&1; then
            echo LOGIN_OK
            kill ${'$'}WRITER 2>/dev/null || true
            exit 0
          fi
          sleep 5
        done
        kill ${'$'}WRITER 2>/dev/null || true
        if agy login --status >/dev/null 2>&1; then echo LOGIN_OK; exit 0; fi
        echo LOGIN_FAIL
        exit 1
    """.trimIndent()
    else -> null
    }
}

/**
 * P1.5-b5: one-tap CLI install for account logins whose CLI is missing
 * inside the sandbox (device: `DETAIL=agy (Antigravity CLI) is not
 * installed LOGIN_FAIL` — a dead end). Progress streams as `DETAIL=`
 * lines (shown live in the WAITING panel); success exits 0 so
 * `InspectorViewModel.installCli` hands straight off to [loginScript].
 *
 * Sources: the official Antigravity CLI installer page
 * (antigravity.google/cli → install.sh) and the npm-hosted official
 * Codex package already used by [loginScript]'s openai branch.
 */
fun cliInstallScript(provider: String): String? = when (loginProviderId(provider)) {
    "gemini" -> """
        echo "DETAIL=Fetching the official Antigravity CLI installer…"
        curl -fsSL https://antigravity.google/cli/install.sh | bash
        if command -v agy >/dev/null 2>&1; then
          echo "DETAIL=agy installed — starting Google sign-in…"
          echo LOGIN_OK
        else
          echo "DETAIL=installer ran but agy is not on PATH"
          echo LOGIN_FAIL
          exit 1
        fi
    """.trimIndent()
    "openai" -> """
        echo "DETAIL=Installing the official Codex CLI from npm…"
        npm install -g @openai/codex@0.177.3 --no-fund --no-audit --loglevel=error
        if command -v codex >/dev/null 2>&1; then
          echo "DETAIL=codex installed — starting sign-in…"
          echo LOGIN_OK
        else
          echo "DETAIL=codex CLI could not be installed"
          echo LOGIN_FAIL
          exit 1
        fi
    """.trimIndent()
    else -> null
}

/**
 * P1.4: the credential store this provider signs into — Sign Out
 * removes exactly what the login created (host vault keys are cleared
 * separately by the caller). Null = nothing on disk to remove.
 */
fun signOutScript(provider: String): String? = when (loginProviderId(provider)) {
    "anthropic" -> "rm -f /root/.claude/.credentials.json"
    "opencode" -> "rm -f /root/.local/share/opencode/auth.json"
    "openai" -> "rm -f /root/.codex/auth.json"
    "gemini" -> "agy logout >/dev/null 2>&1 || rm -rf /root/.gemini/antigravity-cli"
    else -> null
}

/**
 * P1.4: ONE exec that reports which providers are REALLY signed in —
 * credential files on disk (jq-verified for opencode), `agy login
 * --status` for Google, nothing guessed. Emits `VERIFIED=<id>` lines;
 * GitHub is host-side (vault token) and never appears here.
 */
fun accountVerifyScript(): String = """
    [ -s /root/.local/share/opencode/auth.json ] && jq -e 'keys | length > 0' /root/.local/share/opencode/auth.json >/dev/null 2>&1 && echo "VERIFIED=opencode"
    [ -s /root/.claude/.credentials.json ] && echo "VERIFIED=anthropic"
    [ -s /root/.codex/auth.json ] && echo "VERIFIED=openai"
    command -v agy >/dev/null 2>&1 && agy login --status >/dev/null 2>&1 && echo "VERIFIED=gemini"
    echo "VERIFIED_DONE"
    exit 0
""".trimIndent()

/** UI state of one running account login. */
enum class LoginStatus { WAITING, OK, FAILED }

data class ProviderLoginState(
    val provider: String,
    val url: String? = null,
    val code: String? = null,
    val status: LoginStatus = LoginStatus.WAITING,
    val detail: String? = null,
)
