package ai.kubedroid.core.sandbox

import java.io.File
import java.util.concurrent.TimeUnit

/** Names of the engine binaries shipped read-only in nativeLibraryDir. */
object NativeEngine {
    const val SHROOT_CLI = "libshroot.so"
    const val PROOT = "libproot.so"
    const val PROOT_LOADER = "libproot_loader.so"
    const val BUSYBOX = "libbusybox.so"
    const val GUEST_IMAGE = "libshroot_guest_image.so"

    /** Timeout for quick engine self-checks (`--version`, `--probe`). */
    const val PROBE_TIMEOUT_MS = 15_000L
}

data class ExecResult(val exitCode: Int, val output: String, val tail: String = "") {
    val succeeded: Boolean get() = exitCode == 0

    /** Best diagnostic text: exact rolling tail, else the raw capture. */
    fun diagnostics(): String = tail.ifBlank { OutputTail.render(output) }
}

/**
 * Runs an engine binary with a hard timeout and captures its combined
 * output. Every failure carries the exit code and output so the bootstrap
 * stage can surface a technical diagnostic instead of a silent fallback.
 */
fun execCapture(command: List<String>, timeoutMs: Long = NativeEngine.PROBE_TIMEOUT_MS): ExecResult {
    val process = ProcessBuilder(command)
        .redirectErrorStream(true)
        .start()
    val output = StringBuilder()
    try {
        process.inputStream.bufferedReader().use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                if (output.length < 8_192) {
                    output.appendLine(line)
                }
            }
        }
        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            return ExecResult(-1, "timed out after ${timeoutMs}ms: ${command.joinToString(" ")}")
        }
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
    return ExecResult(process.exitValue(), output.toString().trim())
}

/**
 * Raw facts collected before the engine is chosen. The decision itself is
 * pure ([decideEngine]) so it is unit-testable without a device.
 */
data class EngineProbeFacts(
    val kernel: EngineChoice,
    val shrootCliPresent: Boolean,
    val shrootCliRuns: Boolean,
    val shrootCliOutput: String,
    val prootPresent: Boolean,
    val prootLoaderPresent: Boolean,
    val busyboxPresent: Boolean,
)

enum class EngineDecision { SHROOT, PROOT, NONE }

/**
 * Kernel floor (Shroot 5.15+) AND binary availability decide the engine.
 * NONE means neither engine is usable — the bootstrap fails loudly with a
 * diagnostic rather than pretending a sandbox exists.
 */
fun decideEngine(facts: EngineProbeFacts): EngineDecision = when {
    facts.busyboxPresent &&
        facts.kernel == EngineChoice.SHROOT &&
        facts.shrootCliPresent &&
        facts.shrootCliRuns -> EngineDecision.SHROOT
    facts.busyboxPresent &&
        facts.prootPresent &&
        facts.prootLoaderPresent -> EngineDecision.PROOT
    else -> EngineDecision.NONE
}

/** Human-readable reasons for a [EngineDecision.NONE] verdict. */
fun engineMissingReasons(facts: EngineProbeFacts): List<String> = buildList {
    if (!facts.busyboxPresent) add("libbusybox.so is missing from nativeLibraryDir")
    if (facts.kernel != EngineChoice.SHROOT) {
        add("kernel ${System.getProperty("os.version") ?: "unknown"} is below the Shroot floor (5.15)")
    }
    if (!facts.shrootCliPresent) add("libshroot.so is missing from nativeLibraryDir")
    if (facts.shrootCliPresent && !facts.shrootCliRuns) {
        add("libshroot.so --version failed: ${facts.shrootCliOutput.ifBlank { "no output" }}")
    }
    if (!facts.prootPresent) add("libproot.so is missing from nativeLibraryDir")
    if (!facts.prootLoaderPresent) add("libproot_loader.so is missing from nativeLibraryDir")
}

object EngineProbe {
    /** Collects the raw facts: kernel gate plus real executions of the shipped binaries. */
    fun collect(paths: SandboxPaths): EngineProbeFacts {
        val kernel = KernelSupport.engineFor(System.getProperty("os.version") ?: "")
        val cli = paths.shrootCli
        val version = if (cli.isFile && cli.canExecute()) {
            execCapture(listOf(cli.absolutePath, "--version"))
        } else {
            ExecResult(-1, "libshroot.so not executable")
        }
        return EngineProbeFacts(
            kernel = kernel,
            shrootCliPresent = cli.isFile && cli.canExecute(),
            shrootCliRuns = version.succeeded,
            shrootCliOutput = version.output,
            prootPresent = paths.proot.isFile && paths.proot.canExecute(),
            prootLoaderPresent = paths.prootLoader.isFile,
            busyboxPresent = paths.busybox.isFile && paths.busybox.canExecute(),
        )
    }
}

/**
 * Resolves the runtime directory check `shroot --probe` performs: helpers
 * ship in nativeLibraryDir next to the CLI, so no extraction is involved.
 */
fun probeShrootRuntime(paths: SandboxPaths): ExecResult {
    val command = listOf(
        paths.shrootCli.absolutePath,
        "--library", paths.shrootLibrary.absolutePath,
        "--runtime", paths.shrootRuntimeDir().absolutePath,
        "--probe",
    )
    return execCapture(command)
}

/**
 * Helpers the CLI resolves relative to `--runtime`: `cli.c` hardcodes the
 * image/supervisor/bootstrap names, so their absence means fetch_native_libs
 * did not run — surfaced before any command is attempted.
 */
fun missingShrootHelpers(paths: SandboxPaths): List<String> {
    val required = listOf(
        NativeEngine.GUEST_IMAGE,
        "libshroot_guest_supervisor.so",
        "libshroot_guest_bootstrap.so",
    )
    val dir = paths.shrootRuntimeDir()
    return required.filter { !File(dir, it).isFile }
}
