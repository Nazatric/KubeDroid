package dev.nazatric.kubedroid.core.runtime

/** Small shell scripts stored inside the selected rootfs. */
object LinuxSetupScripts {
    fun setupToolsCommand(distro: LinuxDistro): String = when (distro) {
        LinuxDistro.UBUNTU -> ubuntuSetupCommand()
        LinuxDistro.ALPINE -> "apk update && apk add --no-cache git curl ca-certificates nodejs npm python3 && command -v git && command -v curl && command -v python3"
    }

    fun setupToolsScript(distro: LinuxDistro): String = """#!/bin/sh
set -eu
if [ "${'$'}{1:-}" != "--force" ] && command -v git >/dev/null 2>&1 && command -v curl >/dev/null 2>&1 && command -v python3 >/dev/null 2>&1 && command -v node >/dev/null 2>&1 && command -v npm >/dev/null 2>&1 && node -p 'parseInt(process.versions.node, 10) >= 20 ? 0 : 1' 2>/dev/null | grep -qx 0 && npm --version >/dev/null 2>&1; then
  echo "Already set up! Node ${'$'}(node -v) & git are ready."
  exit 0
fi
${setupToolsCommand(distro)}
"""

    fun agentWrapperScript(): String = """#!/bin/sh
set -eu
export DISPLAY=:1
export NODE_OPTIONS=--dns-result-order=ipv4first
action="${'$'}{1:-}"
agent="${'$'}{2:-}"
case "${'$'}agent" in
  opencode) package=opencode-ai; binary=opencode; name=OpenCode; login_cmd='opencode auth login'; run_cmd='opencode'; acp_cmd='opencode --print-logs acp' ;;
  claude) package=@anthropic-ai/claude-code; binary=claude; name='Claude Code'; login_cmd='claude'; run_cmd='claude'; acp_cmd='' ;;
  codex) package=@openai/codex; binary=codex; name=Codex; login_cmd='codex login'; run_cmd='codex'; acp_cmd='' ;;
  gemini) package=@google/gemini-cli; binary=gemini; name='Gemini CLI'; login_cmd='gemini'; run_cmd='gemini'; acp_cmd='gemini --experimental-acp' ;;
  *) echo 'Unknown agent.' >&2; exit 2 ;;
esac
run_npm() {
  if command -v npm >/dev/null 2>&1 && npm --version >/dev/null 2>&1; then
    npm "${'$'}@"
  elif [ -f /usr/local/lib/node_modules/npm/bin/npm-cli.js ] && node /usr/local/lib/node_modules/npm/bin/npm-cli.js --version >/dev/null 2>&1; then
    node /usr/local/lib/node_modules/npm/bin/npm-cli.js "${'$'}@"
  else
    echo 'npm is missing; running setup...'
    bash /workspace/.kubedroid/bin/kubedroid-setup-tools
    node /usr/local/lib/node_modules/npm/bin/npm-cli.js "${'$'}@"
  fi
}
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
    if ! command -v node >/dev/null 2>&1 || ! command -v npm >/dev/null 2>&1 || ! node -p 'parseInt(process.versions.node, 10) >= 20 ? 0 : 1' 2>/dev/null | grep -qx 0 || ! npm --version >/dev/null 2>&1; then
      echo 'npm is missing; running setup...'
      bash /workspace/.kubedroid/bin/kubedroid-setup-tools
    fi
    printf 'Installing %s...\n' "${'$'}name"
    run_npm install -g --no-fund --no-audit --progress=true "${'$'}package"
    chmod -R a+rX "/usr/local/lib/node_modules/${'$'}package" 2>/dev/null || true
    chmod 0755 "/usr/local/bin/${'$'}binary" 2>/dev/null || true
    printf 'Done! %s is ready.\n' "${'$'}name"
    ;;
  uninstall)
    run_npm uninstall -g "${'$'}package"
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

    fun guiScript(distro: LinuxDistro): String = if (distro == LinuxDistro.UBUNTU) UBUNTU_GUI_SCRIPT else ALPINE_GUI_SCRIPT

    private fun ubuntuSetupCommand(): String = """export DEBIAN_FRONTEND=noninteractive
mkdir -p /var/lib/apt/lists/partial /var/cache/apt/archives/partial
dpkg --configure -a || true
apt-get -o Acquire::Retries=2 update
apt-get -o Dpkg::Options::=--force-confnew -o Acquire::Retries=2 install -y --no-install-recommends git curl ca-certificates xz-utils python3-minimal
need_node=1
if command -v node >/dev/null 2>&1 && [ -f /usr/local/lib/node_modules/npm/bin/npm-cli.js ] && node /usr/local/lib/node_modules/npm/bin/npm-cli.js -v >/dev/null 2>&1; then
  major=${'$'}(node -p "parseInt(process.versions.node, 10)" 2>/dev/null || echo 0)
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
  echo "Downloading Node.js ${'$'}filename..."
  curl -fL --progress-bar "${'$'}base/${'$'}filename" -o "${'$'}archive"
  printf '%s  %s\n' "${'$'}expected" "${'$'}archive" | sha256sum -c -
  echo "Unpacking Node.js..."
  tar -xJf /tmp/node.tar.xz -C /usr/local --strip-components=1 --no-same-owner
  rm -f /tmp/node.tar.xz
fi
chmod -R a+rX /usr/local/bin /usr/local/lib/node_modules/npm 2>/dev/null || true
chmod 0755 /usr/local/bin/node /usr/local/bin/npm /usr/local/bin/npx \
  /usr/local/lib/node_modules/npm/bin/npm-cli.js \
  /usr/local/lib/node_modules/npm/bin/npx-cli.js 2>/dev/null || true
node -v
node /usr/local/lib/node_modules/npm/bin/npm-cli.js -v
command -v git >/dev/null && command -v curl >/dev/null && command -v python3 >/dev/null
echo "Done! Node ${'$'}(node -v) & git are ready.""""

    private val UBUNTU_GUI_SCRIPT = """#!/bin/sh
set -eu
export DISPLAY=:1
ACTION="${'$'}{1:-status}"
PIDS=/tmp/kubedroid-gui.pids
PASSFILE=/tmp/kubedroid-gui.passwd
stop_session() {
  if [ -f "${'$'}PIDS" ]; then
    xpid=; fpid=; tpid=; vpid=; port=
    read -r xpid fpid tpid vpid port < "${'$'}PIDS" || true
    for pid in "${'$'}xpid" "${'$'}fpid" "${'$'}tpid" "${'$'}vpid"; do case "${'$'}pid" in ''|-|*[!0-9]*) ;; *) kill "${'$'}pid" 2>/dev/null || true ;; esac; done
    for pid in "${'$'}xpid" "${'$'}fpid" "${'$'}tpid" "${'$'}vpid"; do case "${'$'}pid" in ''|-|*[!0-9]*) ;; *) i=0; while kill -0 "${'$'}pid" 2>/dev/null && [ "${'$'}i" -lt 20 ]; do sleep 0.1; i=${'$'}((i + 1)); done; if kill -0 "${'$'}pid" 2>/dev/null; then kill -KILL "${'$'}pid" 2>/dev/null || true; fi ;; esac; done
  fi
  rm -f "${'$'}PIDS" "${'$'}PASSFILE" /tmp/.X1-lock /tmp/.X11-unix/X1
}
print_failure_logs() {
  echo XVNC_FAILED >&2
  if [ -f /tmp/kubedroid-xvnc.log ]; then tail -n 30 /tmp/kubedroid-xvnc.log >&2 || true; fi
}
start_daemon() {
  log="${'$'}1"; shift
  if command -v setsid >/dev/null 2>&1; then setsid "${'$'}@" </dev/null >"${'$'}log" 2>&1 &
  else "${'$'}@" </dev/null >"${'$'}log" 2>&1 & fi
  printf '%s' "${'$'}!"
}
valid_pid() { case "${'$'}1" in ''|-|*[!0-9]*) return 1 ;; *) return 0 ;; esac; }
case "${'$'}ACTION" in
  install)
    export DEBIAN_FRONTEND=noninteractive
    echo 'Preparing desktop packages...'
    dpkg --configure -a || true
    apt-get update
    apt-get install -y --no-install-recommends tigervnc-standalone-server tigervnc-tools xvfb x11vnc fluxbox xterm x11-utils xdotool wmctrl xclip procps
    echo 'Done! Desktop is ready.' ;;
  status)
    if command -v fluxbox >/dev/null 2>&1 && command -v xterm >/dev/null 2>&1 && { command -v Xvnc >/dev/null 2>&1 || command -v Xtigervnc >/dev/null 2>&1 || { command -v Xvfb >/dev/null 2>&1 && command -v x11vnc >/dev/null 2>&1; }; }; then echo INSTALLED; else echo NOT_INSTALLED; fi
    if [ -f "${'$'}PIDS" ]; then
      read -r xpid fpid tpid vpid port < "${'$'}PIDS" || { echo STOPPED; exit 0; }
      if valid_pid "${'$'}xpid" && valid_pid "${'$'}fpid" && valid_pid "${'$'}tpid" && kill -0 "${'$'}xpid" 2>/dev/null && kill -0 "${'$'}fpid" 2>/dev/null && kill -0 "${'$'}tpid" 2>/dev/null && { ! valid_pid "${'$'}vpid" || kill -0 "${'$'}vpid" 2>/dev/null; }; then echo "RUNNING ${'$'}port"; else echo STOPPED; fi
    else echo STOPPED; fi ;;
  start)
    W="${'$'}{2:-}"; H="${'$'}{3:-}"; PORT="${'$'}{4:-}"
    case "${'$'}W" in ''|*[!0-9]*) echo 'Invalid width' >&2; exit 2 ;; esac
    case "${'$'}H" in ''|*[!0-9]*) echo 'Invalid height' >&2; exit 2 ;; esac
    case "${'$'}PORT" in ''|*[!0-9]*) echo 'Invalid port' >&2; exit 2 ;; esac
    [ "${'$'}W" -ge 480 ] && [ "${'$'}W" -le 1920 ] && [ "${'$'}H" -ge 480 ] && [ "${'$'}H" -le 1920 ] && [ "${'$'}PORT" -ge 5901 ] && [ "${'$'}PORT" -le 5999 ] || { echo 'Size or port is outside the allowed range' >&2; exit 2; }
    stop_session
    command -v fluxbox >/dev/null && command -v xterm >/dev/null || { echo 'Install desktop packages first' >&2; exit 1; }
    if ! command -v Xvnc >/dev/null 2>&1 && ! command -v Xtigervnc >/dev/null 2>&1 && { ! command -v Xvfb >/dev/null 2>&1 || ! command -v x11vnc >/dev/null 2>&1; }; then echo 'Install a VNC X server or Xvfb and x11vnc first' >&2; exit 1; fi
    HOST_PASSFILE=/workspace/.kubedroid/gui.passwd
    if [ -f "${'$'}HOST_PASSFILE" ]; then
      [ "${'$'}(wc -c < "${'$'}HOST_PASSFILE" | tr -d ' ')" = 8 ] || { echo 'The workspace VNC password file must contain exactly 8 bytes.' >&2; exit 1; }
      cp "${'$'}HOST_PASSFILE" "${'$'}PASSFILE"
    else
      [ -n "${'$'}{KUBEDROID_VNC_PASS:-}" ] || { echo 'VNC password is required' >&2; exit 2; }
      if ! x11vnc -storepasswd "${'$'}KUBEDROID_VNC_PASS" "${'$'}PASSFILE" >/dev/null 2>&1; then echo 'Could not create the VNC password file.' >&2; unset KUBEDROID_VNC_PASS; exit 1; fi
    fi
    [ -s "${'$'}PASSFILE" ] && [ "${'$'}(wc -c < "${'$'}PASSFILE" | tr -d ' ')" = 8 ] || { echo 'The VNC password file must contain exactly 8 bytes.' >&2; unset KUBEDROID_VNC_PASS; exit 1; }
    chmod 0600 "${'$'}PASSFILE"
    unset KUBEDROID_VNC_PASS
    mkdir -p /tmp/.X11-unix
    chmod 1777 /tmp/.X11-unix
    XPID=-; FPID=-; TPID=-; VPID=-
    XVNC=$(command -v Xvnc || command -v Xtigervnc || true)
    if [ -n "${'$'}XVNC" ]; then
      XPID="${'$'}(start_daemon /tmp/kubedroid-xvnc.log "${'$'}XVNC" :1 -geometry "${'$'}{W}x${'$'}{H}" -depth 24 -interface 127.0.0.1 -localhost yes -nolisten tcp -rfbport "${'$'}PORT" -rfbauth "${'$'}PASSFILE" -SecurityTypes VncAuth -AlwaysShared)"
    else
      XPID="${'$'}(start_daemon /tmp/kubedroid-xvfb.log Xvfb :1 -screen 0 "${'$'}{W}x${'$'}{H}x24" -nolisten tcp -noreset -ac)"
    fi
    printf '%s %s %s %s %s\n' "${'$'}XPID" "${'$'}FPID" "${'$'}TPID" "${'$'}VPID" "${'$'}PORT" > "${'$'}PIDS"
    i=0
    if [ -n "${'$'}XVNC" ]; then
      while [ "${'$'}i" -lt 100 ]; do
        if ! kill -0 "${'$'}XPID" 2>/dev/null; then break; fi
        if python3 -c 'import socket,sys; s=socket.socket(); s.settimeout(.2); r=s.connect_ex(("127.0.0.1", int(sys.argv[1]))); s.close(); raise SystemExit(0 if r == 0 else 1)' "${'$'}PORT" >/dev/null 2>&1; then break; fi
        sleep 0.1; i=${'$'}((i + 1))
      done
      if ! python3 -c 'import socket,sys; s=socket.socket(); s.settimeout(.2); r=s.connect_ex(("127.0.0.1", int(sys.argv[1]))); s.close(); raise SystemExit(0 if r == 0 else 1)' "${'$'}PORT" >/dev/null 2>&1; then print_failure_logs; stop_session; exit 1; fi
    else
      i=0; while [ ! -S /tmp/.X11-unix/X1 ] && [ "${'$'}i" -lt 60 ]; do if ! kill -0 "${'$'}XPID" 2>/dev/null; then break; fi; sleep 0.1; i=${'$'}((i + 1)); done
      if [ ! -S /tmp/.X11-unix/X1 ] || ! kill -0 "${'$'}XPID" 2>/dev/null; then print_failure_logs; stop_session; exit 1; fi
      VPID="${'$'}(start_daemon /tmp/kubedroid-x11vnc.log x11vnc -display :1 -noshm -noxrecord -noxfixes -noxdamage -xkb -forever -shared -localhost -rfbport "${'$'}PORT" -rfbauth "${'$'}PASSFILE" -wait 10 -defer 10)"
      printf '%s %s %s %s %s\n' "${'$'}XPID" "${'$'}FPID" "${'$'}TPID" "${'$'}VPID" "${'$'}PORT" > "${'$'}PIDS"
      i=0; while [ "${'$'}i" -lt 100 ]; do
        if ! kill -0 "${'$'}VPID" 2>/dev/null; then break; fi
        if python3 -c 'import socket,sys; s=socket.socket(); s.settimeout(.2); r=s.connect_ex(("127.0.0.1", int(sys.argv[1]))); s.close(); raise SystemExit(0 if r == 0 else 1)' "${'$'}PORT" >/dev/null 2>&1; then break; fi
        sleep 0.1; i=${'$'}((i + 1))
      done
      if ! python3 -c 'import socket,sys; s=socket.socket(); s.settimeout(.2); r=s.connect_ex(("127.0.0.1", int(sys.argv[1]))); s.close(); raise SystemExit(0 if r == 0 else 1)' "${'$'}PORT" >/dev/null 2>&1; then print_failure_logs; stop_session; exit 1; fi
    fi
    FPID="${'$'}(start_daemon /tmp/kubedroid-fluxbox.log env DISPLAY=:1 fluxbox)"
    TPID="${'$'}(start_daemon /tmp/kubedroid-xterm.log env DISPLAY=:1 xterm -geometry 110x32+16+16 -title KubeDroid -e /bin/sh -lc 'cd /workspace 2>/dev/null || cd /root; exec /bin/sh')"
    printf '%s %s %s %s %s\n' "${'$'}XPID" "${'$'}FPID" "${'$'}TPID" "${'$'}VPID" "${'$'}PORT" > "${'$'}PIDS"
    echo "READY ${'$'}PORT"
    exit 0 ;;
  app)
    APP="${'$'}{2:-}"
    [ -f "${'$'}PIDS" ] || { echo 'Start the desktop first' >&2; exit 1; }
    read -r xpid fpid tpid vpid port < "${'$'}PIDS" || { echo 'Desktop is not running' >&2; exit 1; }
    valid_pid "${'$'}xpid" && valid_pid "${'$'}fpid" && kill -0 "${'$'}xpid" 2>/dev/null && kill -0 "${'$'}fpid" 2>/dev/null || { echo 'Desktop is not running' >&2; exit 1; }
    case "${'$'}APP" in
      terminal) BINARY=$(command -v xterm || true) ;;
      browser)
        BINARY=
        for candidate in chromium chromium-browser firefox; do if command -v "${'$'}candidate" >/dev/null 2>&1; then BINARY=$(command -v "${'$'}candidate"); break; fi; done ;;
      files)
        BINARY=
        for candidate in thunar pcmanfm nautilus; do if command -v "${'$'}candidate" >/dev/null 2>&1; then BINARY=$(command -v "${'$'}candidate"); break; fi; done ;;
      *) echo 'Choose terminal, browser, or files.' >&2; exit 2 ;;
    esac
    [ -n "${'$'}BINARY" ] || { echo "No ${'$'}APP app is installed" >&2; exit 1; }
    start_daemon "/tmp/kubedroid-gui-app-${'$'}APP.log" env DISPLAY=:1 "${'$'}BINARY" >/dev/null
    echo "OPENED ${'$'}APP" ;;
  stop) stop_session; echo STOPPED ;;
  ports)
    EXCLUDE="${'$'}{2:-}"
    for table in /proc/net/tcp /proc/net/tcp6; do [ -r "${'$'}table" ] && awk -v exclude="${'$'}EXCLUDE" 'function hexdec(s, n,i,c) { n=0; for(i=1;i<=length(s);i++){c=index("0123456789ABCDEF",toupper(substr(s,i,1)))-1;if(c<0)return -1;n=n*16+c} return n } NR > 1 && ${'$'}4 == "0A" { split(${'$'}2, a, ":"); ip=toupper(a[1]); port=hexdec(a[2]); ok=(length(ip)==8 ? (ip=="0100007F" || ip=="00000000") : (ip=="00000000000000000000000000000001" || ip=="00000000000000000000000001000000" || ip=="00000000000000000000000000000000")); if(ok && port != exclude) print port }' "${'$'}table"; done | sort -n -u ;;
  *) echo 'Use install, status, start, stop, or ports.' >&2; exit 2 ;;
esac
"""

    private val ALPINE_GUI_SCRIPT = UBUNTU_GUI_SCRIPT
        .replace("apt-get update", "apk update")
        .replace(
            "apt-get install -y --no-install-recommends tigervnc-standalone-server tigervnc-tools xvfb x11vnc fluxbox xterm x11-utils xdotool wmctrl xclip procps",
            "apk add --no-cache xvfb x11vnc fluxbox xterm xdpyinfo xdotool wmctrl xclip procps\napk add --no-cache tigervnc || echo 'TigerVNC server unavailable; using Xvfb fallback'",
        )
        .replace("dpkg --configure -a || true", ":")

}
