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
) {
    val processBuilder: ProcessBuilder
        get() = ProcessBuilder(args).apply { environment().putAll(environment) }
}

object SandboxCommand {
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
     */
    fun assertNoHostStorage(args: List<String>) {
        for (arg in args) {
            for (marker in HOST_STORAGE_MARKERS) {
                if (arg.contains(marker)) {
                    throw SandboxJailViolation(
                        "container command references host storage '$marker': ${args.joinToString(" ")}",
                    )
                }
            }
        }
        val rootfsArgs = args.filter { it.startsWith("/data/") || it.startsWith("/storage/") }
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
    ): ContainerCommand {
        require(command.isNotEmpty()) { "container command must not be empty" }
        val resolv = File(paths.root, "etc/resolv.conf")
        val args = buildList {
            add(paths.proot.absolutePath)
            add("-0")
            add("-r"); add(paths.rootfs.absolutePath)
            add("-b"); add("/dev")
            add("-b"); add("/proc")
            add("-b"); add("/sys")
            add("-b"); add("${resolv.absolutePath}:/etc/resolv.conf")
            for ((host, guest) in extraBinds) {
                add("-b"); add("$host:$guest")
            }
            add("-w"); add("/root")
            add("--kill-on-exit")
            add("--path=$GUEST_PATH")
            add("--")
            addAll(command)
        }
        assertNoHostStorage(args)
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
            add("--dns"); add("8.8.8.8")
            add("--dns"); add("1.1.1.1")
            add("--")
            addAll(command)
        }
        assertNoHostStorage(args)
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
    ): ContainerCommand {
        require(command.isNotEmpty()) { "container command must not be empty" }
        val base = when (engine) {
            EngineChoice.SHROOT -> shroot(paths, command, paths.shrootRuntimeDir())
            EngineChoice.PROOT -> proot(paths, command)
        }
        return base.copy(environment = base.environment + extraEnv)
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

    /** `claude -p` headless print mode with stream-json on both ends. */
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
            extraEnv,
        )
    }

    /** Copies a resolvable DNS file the PRoot bind source requires. */
    fun writeResolvConf(paths: SandboxPaths): File {
        val resolv = File(paths.root, "etc/resolv.conf")
        resolv.parentFile?.mkdirs()
        resolv.writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
        return resolv
    }
}
