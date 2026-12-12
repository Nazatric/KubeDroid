package ai.kubedroid.core.sandbox

import java.io.File

/**
 * Pure builders for the bootstrap's archive-install and self-test shell
 * steps (M6 hardening). Every path/layout assumption lives here as
 * testable logic instead of inline one-off strings: the pinned OpenCode
 * GitHub asset extracts `./opencode` at the archive root while npm-style
 * archives nest it under `package/bin/` — the Agents stage broke on device
 * by hardcoding one layout, so resolution is now dynamic and unit tested.
 *
 * All scripts are plain `sh` (no bashisms): the container's default shell
 * is dash (`sh`), and every loop is bounded so a stage can never hang.
 */
object BootstrapScripts {

    /** POSIX single-quote escaping for values that come from container output. */
    fun shq(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /**
     * Picks the executable inside an extracted archive. Preference order:
     * npm layout (`package/bin/<name>`), `bin/<name>`, archive root
     * (`<dir>/<name>`), then any other file with exactly that name.
     * Returns null when nothing matches — the caller must fail loudly with
     * a directory listing, never with a guessed path.
     */
    fun resolveExecutable(dir: String, name: String, candidates: List<String>): String? {
        val found = candidates.map { it.trim() }.filter { it.isNotEmpty() }
        if (found.isEmpty()) return null
        val preferred = listOf(
            "$dir/package/bin/$name",
            "$dir/bin/$name",
            "$dir/$name",
        )
        preferred.firstOrNull { it in found }?.let { return it }
        return found.firstOrNull { it.substringAfterLast('/') == name }
    }

    /**
     * Phase 1 of an archive install (stdin = the pinned archive bytes):
     * unpack into a fresh temp dir, print `DIR=<path>` for the host-side
     * resolver, then list every regular file named [name].
     */
    fun extractCandidatesScript(name: String): String =
        "set -e; d=\$(mktemp -d); echo \"DIR=\$d\"; " +
            "tar -xzf - -C \"\$d\"; " +
            "find \"\$d\" -type f -name $name"

    /** Phase 2: install the resolved binary, clean up, verify it runs. */
    fun installExecutableScript(
        dir: String,
        binary: String,
        target: String,
        verifyCommand: String,
    ): String =
        "set -e; mkdir -p ${shq(target.substringBeforeLast('/', "/"))}; " +
            "install -m 0755 ${shq(binary)} ${shq(target)}; " +
            "rm -rf ${shq(dir)}; " +
            "$verifyCommand && echo INSTALL_OK"

    /** Failure path: loud listing of what the archive actually contained. */
    fun listArchiveScript(dir: String): String =
        "ls -laR ${shq(dir)}; rm -rf ${shq(dir)}"

    /** Raw (non-archive) binary straight into the target, then verify. */
    fun rawBinaryInstallScript(target: String, verifyCommand: String): String =
        "set -e; mkdir -p ${shq(target.substringBeforeLast('/', "/"))}; " +
            "cat > ${shq(target)} && chmod 755 ${shq(target)}; " +
            "$verifyCommand && echo INSTALL_OK"

    /**
     * True when [file] starts with the gzip magic number (1f 8b) — i.e. it
     * is a tarball rather than a raw ELF. The pinned Claude asset is the
     * raw binary (verified against Anthropic's bootstrap.sh, which
     * downloads and `chmod +x`s it directly); this guard keeps the install
     * correct even if the channel switches to a compressed archive.
     */
    fun looksGzip(file: File): Boolean {
        val header = ByteArray(2)
        val read = file.inputStream().use { stream ->
            var offset = 0
            while (offset < header.size) {
                val n = stream.read(header, offset, header.size - offset)
                if (n < 0) break
                offset += n
            }
            offset
        }
        return read == 2 && header[0] == 0x1f.toByte() && header[1] == 0x8b.toByte()
    }

    /**
     * Skill pre-seed: `npm pack` the pinned unslop-anything tarball, locate
     * SKILL.md dynamically (the package nests it under
     * `skills/unslop-anything/`, not at the tarball root), copy the skill
     * tree into the shared dir, then link it into all three agent skill
     * paths — ~/.agents, ~/.config/opencode and ~/.claude.
     */
    fun skillScript(): String = buildString {
        appendLine("set -e")
        appendLine("cd /tmp")
        appendLine("npm pack unslop-anything@${SandboxAssets.UNSLOP_VERSION} >/dev/null")
        appendLine("d=\$(mktemp -d)")
        appendLine(
            "tar -xzf unslop-anything-${SandboxAssets.UNSLOP_VERSION}.tgz -C \"\$d\"",
        )
        appendLine("skill_md=\$(find \"\$d\" -type f -name SKILL.md -print -quit)")
        appendLine(
            "if [ -z \"\$skill_md\" ]; then " +
                "echo \"SKILL.md missing from unslop-anything tarball; contents:\" >&2; " +
                "ls -laR \"\$d\" >&2; rm -rf \"\$d\"; exit 1; fi",
        )
        appendLine("src=\$(dirname \"\$skill_md\")")
        appendLine("mkdir -p ${SandboxAssets.SKILL_DIR}")
        appendLine("cp -r \"\$src/.\" ${SandboxAssets.SKILL_DIR}/")
        appendLine("rm -rf \"\$d\"")
        appendLine("test -f ${SandboxAssets.SKILL_RELATIVE_PATH}")
        appendLine(
            "mkdir -p /root/.agents/skills /root/.claude/skills /root/.config/opencode/skills",
        )
        appendLine(
            "ln -sfn ${SandboxAssets.SKILL_DIR} /root/.agents/skills/unslop-anything",
        )
        appendLine(
            "ln -sfn ${SandboxAssets.SKILL_DIR} /root/.claude/skills/unslop-anything",
        )
        appendLine(
            "ln -sfn ${SandboxAssets.SKILL_DIR} /root/.config/opencode/skills/unslop-anything",
        )
        appendLine("test -f /root/.agents/skills/unslop-anything/SKILL.md")
        appendLine("test -f /root/.claude/skills/unslop-anything/SKILL.md")
        appendLine("test -f /root/.config/opencode/skills/unslop-anything/SKILL.md")
        append("echo SKILL_OK")
    }

    /**
     * Boot self-test: runtimes + agent CLIs + skill links + X display, then
     * two live service probes — the host MCP endpoint on loopback and a
     * bounded `opencode serve` boot on a per-run port. Every wait is capped
     * (curl --max-time, fixed loop iterations) so nothing can hang.
     */
    fun selftestScript(): String = buildString {
        appendLine("set -e")
        appendLine("node --version >/dev/null")
        appendLine("python3 --version >/dev/null")
        appendLine("git --version >/dev/null")
        appendLine("rg --version >/dev/null")
        appendLine("jq --version >/dev/null")
        appendLine("opencode --version >/dev/null")
        appendLine("claude --version >/dev/null")
        appendLine("command -v scrot >/dev/null")
        appendLine("command -v zstd >/dev/null")
        appendLine("command -v curl >/dev/null")
        appendLine("test -f ${SandboxAssets.SKILL_RELATIVE_PATH}")
        appendLine("test -f /root/.agents/skills/unslop-anything/SKILL.md")
        appendLine("test -f /root/.config/opencode/skills/unslop-anything/SKILL.md")
        appendLine("test -S /tmp/.X11-unix/X1")
        // Host MCP probe: any HTTP status (200/400/401/406) proves the
        // endpoint is listening; 000/empty means connection refused.
        appendLine(
            "mcp_code=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 -X POST " +
                "-H 'Content-Type: application/json' " +
                "-H 'Accept: application/json, text/event-stream' " +
                "-d '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"," +
                "\"params\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{}," +
                "\"clientInfo\":{\"name\":\"selftest\",\"version\":\"1\"}}}' " +
                "http://127.0.0.1:8787/mcp || true)",
        )
        appendLine(
            "case \"\$mcp_code\" in 000|\"\") " +
                "echo \"host MCP not answering on 127.0.0.1:8787 (code=\$mcp_code)\" >&2; " +
                "exit 1;; esac",
        )
        // opencode serve probe: per-run port avoids colliding with a stale
        // server from an interrupted bootstrap; bounded polling, then kill.
        appendLine("port=\$((4200 + (\$\$ % 700)))")
        appendLine(
            "opencode serve --hostname 127.0.0.1 --port \"\$port\" " +
                ">/tmp/oc-serve.log 2>&1 &",
        )
        appendLine("ocpid=\$!")
        appendLine("serve_ok=''")
        appendLine("i=0")
        appendLine("while [ \"\$i\" -lt 20 ]; do")
        appendLine(
            "  code=\$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 " +
                "\"http://127.0.0.1:\$port/\" || true)",
        )
        appendLine("  if [ \"\$code\" != \"000\" ] && [ -n \"\$code\" ]; " +
            "then serve_ok=1; break; fi")
        appendLine("  kill -0 \"\$ocpid\" 2>/dev/null || break")
        appendLine("  sleep 1")
        appendLine("  i=\$((i + 1))")
        appendLine("done")
        // P1.1: TERM, bounded reap, KILL fallback, then waitpid — an
        // interrupted self-test must never leak the probe serve (it would
        // hold a loopback port against the real adapter boot later).
        appendLine("kill \"\$ocpid\" 2>/dev/null || true")
        appendLine("i=0")
        appendLine("while kill -0 \"\$ocpid\" 2>/dev/null && [ \"\$i\" -lt 5 ]; do sleep 1; i=\$((i + 1)); done")
        appendLine("if kill -0 \"\$ocpid\" 2>/dev/null; then kill -9 \"\$ocpid\" 2>/dev/null || true; fi")
        appendLine("wait \"\$ocpid\" 2>/dev/null || true")
        appendLine("if [ -z \"\$serve_ok\" ]; then")
        appendLine("  echo \"opencode serve did not answer on :\$port\" >&2")
        appendLine("  tail -n 20 /tmp/oc-serve.log >&2 || true")
        appendLine("  exit 1")
        appendLine("fi")
        append("echo SELFTEST_OK")
    }
}
