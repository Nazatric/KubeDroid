package dev.nazatric.kubedroid.core.runtime

/** Small shell scripts stored inside the selected rootfs. */
object LinuxSetupScripts {
    fun setupToolsCommand(distro: LinuxDistro): String = when (distro) {
        LinuxDistro.UBUNTU -> ubuntuSetupCommand()
        LinuxDistro.ALPINE -> "apk update && apk add --no-cache git curl ca-certificates nodejs npm python3 && command -v git && command -v curl && command -v python3"
    }

    fun setupToolsScript(distro: LinuxDistro): String = "#!/bin/sh\nset -e\n${setupToolsCommand(distro)}\n"

    fun agentWrapperScript(): String = """#!/bin/sh
set -eu
action="${'$'}{1:-}"
agent="${'$'}{2:-}"
case "${'$'}agent" in
  opencode) package=opencode-ai; binary=opencode; name=OpenCode; login_cmd='opencode auth login'; run_cmd='opencode'; acp_cmd='opencode acp' ;;
  claude) package=@anthropic-ai/claude-code; binary=claude; name='Claude Code'; login_cmd='claude'; run_cmd='claude'; acp_cmd='' ;;
  codex) package=@openai/codex; binary=codex; name=Codex; login_cmd='codex login'; run_cmd='codex'; acp_cmd='' ;;
  gemini) package=@google/gemini-cli; binary=gemini; name='Gemini CLI'; login_cmd='gemini'; run_cmd='gemini'; acp_cmd='gemini --experimental-acp' ;;
  *) echo 'Unknown agent.' >&2; exit 2 ;;
esac
case "${'$'}action" in
  install)
    lock=/tmp/kubedroid-agent-install.lock
    if [ -e "${'$'}lock" ]; then
      lock_pid=${'$'}(cat "${'$'}lock" 2>/dev/null || true)
      case "${'$'}lock_pid" in
        ''|*[!0-9]*) rm -f "${'$'}lock" ;;
        *) if kill -0 "${'$'}lock_pid" 2>/dev/null; then echo 'An install is already running.'; exit 1; fi; rm -f "${'$'}lock" ;;
      esac
    fi
    if ! (set -C; printf '%s\n' "${'$'}${'$'}" > "${'$'}lock") 2>/dev/null; then echo 'An install is already running.'; exit 1; fi
    trap 'rm -f "${'$'}lock"' EXIT
    trap 'exit 129' HUP
    trap 'exit 130' INT
    trap 'exit 143' TERM
    if ! command -v npm >/dev/null 2>&1; then kubedroid-setup-tools; fi
    printf 'Installing %s...\n' "${'$'}name"
    npm install -g --no-fund --no-audit --loglevel=error "${'$'}package"
    printf 'Done! %s is ready.\n' "${'$'}name"
    ;;
  uninstall)
    command -v npm >/dev/null 2>&1 || { echo 'npm is missing. Run setup tools.' >&2; exit 1; }
    npm uninstall -g "${'$'}package"
    printf 'Done! %s removed.\n' "${'$'}name"
    ;;
  login|run|acp)
    root="/root/.kubedroid/agents/${'$'}agent"
    mkdir -p "${'$'}root/config" "${'$'}root/data" "${'$'}root/cache"
    export XDG_CONFIG_HOME="${'$'}root/config" XDG_DATA_HOME="${'$'}root/data" XDG_CACHE_HOME="${'$'}root/cache"
    cd /workspace
    case "${'$'}action" in
      login) set -- ${'$'}login_cmd ;;
      run) set -- ${'$'}run_cmd ;;
      acp)
        if [ -z "${'$'}acp_cmd" ]; then echo 'Use Terminal mode for this agent.' >&2; exit 2; fi
        set -- ${'$'}acp_cmd
        ;;
    esac
    exec "${'$'}@"
    ;;
  *) echo 'Use install, uninstall, login, run, or acp.' >&2; exit 2 ;;
esac
"""

    private fun ubuntuSetupCommand(): String = """export DEBIAN_FRONTEND=noninteractive
mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial
dpkg --configure -a || true
apt-get -o Acquire::Retries=2 update
apt-get -o Dpkg::Options::=--force-confnew -o Acquire::Retries=2 install -y --no-install-recommends git curl ca-certificates xz-utils python3-minimal
need_node=1
if command -v node >/dev/null 2>&1 && command -v npm >/dev/null 2>&1; then
  major=${'$'}(node -p "parseInt(process.versions.node.split('.')[0], 10)" 2>/dev/null || echo 0)
  if [ "${'$'}major" -eq 22 ]; then need_node=0; fi
fi
if [ "${'$'}need_node" -eq 1 ]; then
  base=https://nodejs.org/dist/latest-v22.x
  sums=${'$'}(curl -fsSL "${'$'}base/SHASUMS256.txt")
  filename=${'$'}(printf '%s\n' "${'$'}sums" | awk '${'$'}2 ~ /^node-v22\.[0-9]+\.[0-9]+-linux-arm64\.tar\.xz${'$'}/ { print ${'$'}2; exit }')
  [ -n "${'$'}filename" ] || { echo 'Could not find the Node.js ARM64 archive.' >&2; exit 1; }
  expected=${'$'}(printf '%s\n' "${'$'}sums" | awk -v file="${'$'}filename" '${'$'}2 == file { print ${'$'}1; exit }')
  [ -n "${'$'}expected" ] || { echo 'Could not verify the Node.js archive.' >&2; exit 1; }
  archive=/tmp/node.tar.xz
  curl -fsSL "${'$'}base/${'$'}filename" -o "${'$'}archive"
  printf '%s  %s\n' "${'$'}expected" "${'$'}archive" | sha256sum -c -
  tar -xJf "${'$'}archive" -C /usr/local --strip-components=1
  rm -f "${'$'}archive"
fi
node -v && npm -v
command -v git >/dev/null && command -v curl >/dev/null && command -v python3 >/dev/null"""
}
