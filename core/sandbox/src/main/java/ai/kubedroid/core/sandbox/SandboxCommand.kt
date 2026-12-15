package ai.kubedroid.core.sandbox

import java.io.File

/** Thrown when a command would reference host storage — never caught silently. */
class SandboxJailViolation(message: String) : IllegalArgumentException(message)

/**
 * Pure builders for the two container engines. Commands are constructed as
 * data (argument list + environment map) so unit tests can assert the jail:
 * no `/sdcard`, no `/storage/emulated`, rootfs strictly under `filesDir`.
 */
data class ContainerCommand(
    val args: List<String>,
    val environment: Map<String, String>,
    /**
     * The pure guest-side argv when this command wraps an engine exec
     * (`inEngine`): the single-session multiplexer spawns children with
     * exactly this argv — never a second engine wrapper (M6 lease fix).
     */
    val guestCommand: List<String>? = null,
) {
    val processBuilder: ProcessBuilder
        get() = ProcessBuilder(args).apply { environment().putAll(environment) }
}

object SandboxCommand {

    /**
     * Device DNS servers (set by the app from ConnectivityManager on
     * boot + every network change — see [DnsSync]). Engines read this
     * at invocation time, so new sessions always get fresh resolvers.
     */
    @Volatile
    var dnsServers: List<String> = DnsSync.FALLBACK
    /** Shroot environment name created by `shroot install --name`. */
    const val ENV_NAME = "kubedroid"

    private val HOST_STORAGE_MARKERS = listOf(
        "/sdcard",
        "/storage/emulated",
        "/mnt/sdcard",
        "/mnt/media_rw",
        "/mnt/runtime",
    )

    /** Guest login PATH used by both engines. */
    const val GUEST_PATH =
        "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

    /**
     * Fails hard if any argument would bind or traverse host shared storage.
     * The sandbox jail is filesDir-only; this is the last line of defense
     * behind construction-time review and unit tests.
     *
     * [allowedHostPaths] is the Phase C2 opt-in: the ONE folder the user
     * explicitly picked (Settings -> Sandbox & Tools -> Workspace Folder)
     * may appear as a bind source. Everything else still trips the jail.
     */
    fun assertNoHostStorage(args: List<String>, allowedHostPaths: List<String> = emptyList()) {
        fun allowed(arg: String): Boolean =
            allowedHostPaths.any { arg == it || arg.startsWith("$it:") }
        for (arg in args) {
            if (allowed(arg)) continue
            for (marker in HOST_STORAGE_MARKERS) {
                if (arg.contains(marker)) {
                    throw SandboxJailViolation(
                        "container command references host storage '$marker': ${args.joinToString(" ")}",
                    )
                }
            }
        }
        val rootfsArgs = args.filter {
            (it.startsWith("/data/") || it.startsWith("/storage/")) && !allowed(it)
        }
        for (arg in rootfsArgs) {
            if (arg.startsWith("/storage/")) {
                throw SandboxJailViolation("path outside the app jail: $arg")
            }
        }
    }

    /**
     * PRoot invocation: `-0` fake root, minimal host binds (/dev /proc /sys),
     * an app-owned resolv.conf (Android has no host DNS file), and the
     * PROOT_LOADER pointing at the APK-shipped read-only loader.
     */
    fun proot(
        paths: SandboxPaths,
        command: List<String>,
        extraBinds: List<Pair<String, String>> = emptyList(),
        /** Phase C2: the user-picked folder bind (host, guest). */
        optInBind: Pair<String, String>? = null,
    ): ContainerCommand {
        require(command.isNotEmpty()) { "container command must not be empty" }
        val resolv = File(paths.root, "etc/resolv.conf")
        val binds = extraBinds + listOfNotNull(optInBind)
        val args = buildList {
            add(paths.proot.absolutePath)
            add("-0")
            add("-r"); add(paths.rootfs.absolutePath)
            add("-b"); add("/dev")
            add("-b"); add("/proc")
            add("-b"); add("/sys")
            add("-b"); add("${resolv.absolutePath}:/etc/resolv.conf")
            for ((host, guest) in binds) {
                add("-b"); add("$host:$guest")
            }
            add("-w"); add("/root")
            add("--kill-on-exit")
            add("--path=$GUEST_PATH")
            add("--")
            addAll(command)
        }
        assertNoHostStorage(args, allowedHostPaths = listOfNotNull(optInBind?.first))
        return ContainerCommand(
            args = args,
            environment = mapOf(
                "PROOT_LOADER" to paths.prootLoader.absolutePath,
                "PROOT_TMP_DIR" to paths.tmp.absolutePath,
                "LD_LIBRARY_PATH" to paths.runtimeLib.absolutePath,
                "HOME" to "/root",
                "PATH" to GUEST_PATH,
                "LANG" to "C.UTF-8",
            ),
        )
    }

    /**
     * Shroot invocation: explicit `--library` (environment catalog) and
     * `--runtime` (extracted helpers), then `exec NAME -- COMMAND`.
     */
    fun shroot(
        paths: SandboxPaths,
        command: List<String>,
        runtimeDir: File,
        extraLaunchArgs: List<String> = emptyList(),
        /** Phase C2: the user-picked folder bind (host, guest). */
        optInBind: Pair<String, String>? = null,
    ): ContainerCommand {
        require(command.isNotEmpty()) { "container command must not be empty" }
        val args = buildList {
            add(paths.shrootCli.absolutePath)
            add("--library"); add(paths.shrootLibrary.absolutePath)
            add("--runtime"); add(runtimeDir.absolutePath)
            addAll(extraLaunchArgs)
            add("exec")
            add(ENV_NAME)
            add("--cwd"); add("/root")
            add("--env"); add("HOME=/root")
            add("--env"); add("PATH=$GUEST_PATH")
            dnsServers.forEach { server ->
                add("--dns"); add(server)
            }
            optInBind?.let { (host, guest) ->
                // shroot exec supports --bind/--bind-create HOST GUEST
                // (attachment_option.h); CREATE makes the guest path.
                add("--bind-create"); add(host); add(guest)
            }
            add("--")
            addAll(command)
        }
        assertNoHostStorage(args, allowedHostPaths = listOfNotNull(optInBind?.first))
        return ContainerCommand(args, emptyMap())
    }

    /** `busybox tar` extraction — the symlink- and mode-preserving host extractor. */
    fun busyboxTarExtract(paths: SandboxPaths, archive: File, destDir: File): ContainerCommand {
        destDir.mkdirs()
        val args = listOf(
            paths.busybox.absolutePath,
            "tar",
            "-x",
            "-p",
            "-f", archive.absolutePath,
            "-C", destDir.absolutePath,
        )
        assertNoHostStorage(args)
        return ContainerCommand(args, emptyMap())
    }

    /**
     * Wraps a guest command in the chosen engine and merges extra environment
     * (secrets, engine tuning) into the invocation. Used by long-running
     * agent processes (opencode serve, claude -p) that outlive one call.
     */
    fun inEngine(
        paths: SandboxPaths,
        engine: EngineChoice,
        command: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
        optInBind: Pair<String, String>? = null,
    ): ContainerCommand {
        require(command.isNotEmpty()) { "container command must not be empty" }
        val base = when (engine) {
            EngineChoice.SHROOT -> shroot(
                paths, command, paths.shrootRuntimeDir(), optInBind = optInBind,
            )
            EngineChoice.PROOT -> proot(paths, command, optInBind = optInBind)
        }
        return base.copy(environment = base.environment + extraEnv, guestCommand = command)
    }

    /** `opencode serve` — long-running HTTP server; caller owns the Process. */
    fun opencodeServe(
        paths: SandboxPaths,
        engine: EngineChoice,
        port: Int,
        username: String,
        password: String,
        extraEnv: Map<String, String> = emptyMap(),
    ): ContainerCommand = inEngine(
        paths,
        engine,
        listOf(
            "opencode", "serve",
            "--port", port.toString(),
            "--hostname", "127.0.0.1",
        ),
        mapOf(
            "OPENCODE_SERVER_USERNAME" to username,
            "OPENCODE_SERVER_PASSWORD" to password,
            // Legacy alias still read first by packages/cli/src/env.ts.
            "OPENCODE_PASSWORD" to password,
        ) + extraEnv,
    )

    /**
     * `claude -p` headless print mode with stream-json on both ends.
     *
     * [IS_SANDBOX] pins Claude Code's root guard off: the CLI refuses
     * bypass-permissions mode as uid 0 with
     * "--dangerously-skip-permissions cannot be used with root/sudo
     * privileges" unless the environment says `IS_SANDBOX=1` (exact value).
     * The guest is exactly that case — a throwaway app-jailed container —
     * and the pinned 2.1.345 binary reads this variable (verified against
     * the release binary: the env name and the refusal string are both
     * present in `claude-linux-x64@2.1.345`).
     */
    const val IS_SANDBOX = "IS_SANDBOX"

    fun claudePrint(
        paths: SandboxPaths,
        engine: EngineChoice,
        claudeArgs: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
    ): ContainerCommand {
        require(claudeArgs.isNotEmpty()) { "claude args must not be empty" }
        return inEngine(
            paths,
            engine,
            buildList {
                add("claude")
                add("-p")
                addAll(claudeArgs)
            },
            // Always wins over a caller-supplied value: the launch contract
            // requires the exact string "1" for root bypass.
            extraEnv + (IS_SANDBOX to "1"),
        )
    }

    /**
     * `shroot path NAME` — resolves the host-visible store root so guest
     * files (scrot PNGs) can be read back. Only valid OUTSIDE a live
     * session exec (the store lease is busy while the session holds it);
     * [GuestSession] captures it once during its handshake instead.
     */
    fun shrootPath(paths: SandboxPaths): ContainerCommand {
        val args = buildList {
            add(paths.shrootCli.absolutePath)
            add("--library"); add(paths.shrootLibrary.absolutePath)
            add("--runtime"); add(paths.shrootRuntimeDir().absolutePath)
            add("path")
            add(ENV_NAME)
        }
        assertNoHostStorage(args)
        return ContainerCommand(args, emptyMap())
    }

    /** Writes the device DNS file the PRoot bind source requires. */
    fun writeResolvConf(paths: SandboxPaths): File {
        DnsSync.write(paths, dnsServers)
        return File(paths.root, "etc/resolv.conf")
    }
}
