package ai.kubedroid.core.sandbox

import ai.kubedroid.core.common.Format
import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * The resumable eight-stage bootstrapper.
 *
 * Concurrency model: a single pipeline job on [Dispatchers.IO] walks the
 * stages in order; pause/stop cancel that job (partial downloads and every
 * checkpoint survive); retry/resume relaunch it from the DataStore state.
 * Desktop children live in [SandboxSupervisor] and survive stage pauses —
 * they only die on stop or process death.
 */
class BootstrapPipeline(
    private val context: Context,
    private val paths: SandboxPaths,
    private val store: BootstrapStore,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(SandboxUiState())
    val state: StateFlow<SandboxUiState> = _state.asStateFlow()

    private val downloader = ResumableDownloader(paths)
    val supervisor = SandboxSupervisor(paths)
    val shellRing = ShellRing()

    private var pipelineJob: Job? = null
    private var retryWaiter: CompletableDeferred<Unit>? = null
    private var resumeWaiter: CompletableDeferred<Unit>? = null
    private val shellProcesses = ArrayList<Process>()
    private var lastDetailAt = 0L

    // ---------------------------------------------------------------- hydrate

    /** Rebuilds the observable state from durable checkpoints. */
    suspend fun hydrate() {
        val snap = store.read()
        val done = snap.completed
        val firstIncomplete = BootstrapStage.entries.firstOrNull { it.id !in done }
        val resuming = snap.started && !snap.paused && snap.errorStage == null && firstIncomplete != null
        val stages = BootstrapStage.entries.map { stage ->
            when {
                stage.id in done -> StageUiState(stage, StageStatus.DONE)
                snap.errorStage == stage ->
                    StageUiState(stage, StageStatus.FAILED, error = snap.errorMessage)
                resuming && stage == firstIncomplete ->
                    StageUiState(stage, StageStatus.RUNNING, detail = "resuming…")
                else -> StageUiState(stage)
            }
        }
        val phase = when {
            firstIncomplete == null && done.size == BootstrapStage.entries.size ->
                BootstrapPhase.COMPLETE
            snap.errorStage != null -> BootstrapPhase.FAILED
            snap.paused -> BootstrapPhase.PAUSED
            resuming -> BootstrapPhase.RUNNING
            else -> BootstrapPhase.IDLE
        }
        _state.value = SandboxUiState(
            phase = phase,
            engine = snap.engine,
            stages = stages,
            activeStage = if (resuming) firstIncomplete else null,
            error = snap.errorMessage,
            buildPackEnabled = snap.buildPackEnabled,
        )
    }

    // ---------------------------------------------------------------- controls

    fun start() {
        if (_state.value.phase == BootstrapPhase.COMPLETE) return
        if (pipelineJob?.isActive == true) return
        scope.launch {
            store.markStarted()
            store.setPaused(false)
            _state.update { it.copy(phase = BootstrapPhase.RUNNING, error = null) }
            launchLoop()
        }
    }

    fun pause() {
        if (_state.value.phase != BootstrapPhase.RUNNING) return
        scope.launch {
            store.setPaused(true)
            _state.update { state ->
                state.copy(
                    phase = BootstrapPhase.PAUSED,
                    stages = state.stages.map {
                        if (it.status == StageStatus.RUNNING) it.copy(status = StageStatus.PAUSED) else it
                    },
                )
            }
            pipelineJob?.cancel()
            pipelineJob = null
        }
    }

    fun resume() {
        if (_state.value.phase != BootstrapPhase.PAUSED) return
        scope.launch {
            store.setPaused(false)
            store.clearError()
            _state.update { it.copy(phase = BootstrapPhase.RUNNING, error = null) }
            resumeWaiter?.complete(Unit)
            resumeWaiter = null
            launchLoop()
        }
    }

    fun retry() {
        if (_state.value.phase != BootstrapPhase.FAILED) return
        scope.launch {
            store.clearError()
            _state.update { state ->
                state.copy(
                    phase = BootstrapPhase.RUNNING,
                    error = null,
                    stages = state.stages.map {
                        if (it.status == StageStatus.FAILED) {
                            it.copy(status = StageStatus.PENDING, error = null)
                        } else {
                            it
                        }
                    },
                )
            }
            retryWaiter?.complete(Unit)
            retryWaiter = null
            launchLoop()
        }
    }

    /** Full stop: cancels the pipeline, kills shell + desktop children. */
    fun stopAll() {
        scope.launch {
            store.setPaused(true)
            pipelineJob?.cancel()
            pipelineJob = null
            retryWaiter?.complete(Unit); retryWaiter = null
            resumeWaiter?.complete(Unit); resumeWaiter = null
            killShellProcesses()
            supervisor.stopAll()
            shellRing.append("-- sandbox stopped --")
            _state.update { state ->
                state.copy(
                    phase = BootstrapPhase.PAUSED,
                    activeStage = null,
                    stages = state.stages.map {
                        if (it.status == StageStatus.RUNNING) it.copy(status = StageStatus.PAUSED) else it
                    },
                )
            }
        }
    }

    fun setBuildPack(enabled: Boolean) {
        scope.launch {
            store.setBuildPack(enabled)
            _state.update { it.copy(buildPackEnabled = enabled) }
        }
    }

    fun setShellOpen(open: Boolean) {
        _state.update { it.copy(shellOpen = open) }
    }

    // ------------------------------------------------------------------ loop

    private fun launchLoop() {
        if (pipelineJob?.isActive == true) return
        pipelineJob = scope.launch { runLoop() }
    }

    private suspend fun runLoop() {
        try {
            while (true) {
                val snapshot = _state.value
                val stage = BootstrapStage.entries.firstOrNull {
                    snapshot.stageState(it).status != StageStatus.DONE
                } ?: break

                if (snapshot.phase == BootstrapPhase.PAUSED) {
                    awaitResume()
                    continue
                }
                val stageState = snapshot.stageState(stage)
                if (stageState.status == StageStatus.FAILED) {
                    awaitRetry()
                    continue
                }

                markRunning(stage)
                try {
                    runStage(stage)
                    store.markCompleted(stage)
                    _state.update { s ->
                        s.copy(
                            stages = s.stages.map {
                                if (it.stage == stage) it.copy(status = StageStatus.DONE) else it
                            },
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    val message = technical(failure)
                    Log.e(TAG, "stage ${stage.id} failed", failure)
                    store.recordError(stage, message)
                    _state.update { s ->
                        s.copy(
                            phase = BootstrapPhase.FAILED,
                            activeStage = null,
                            error = message,
                            stages = s.stages.map {
                                if (it.stage == stage) {
                                    it.copy(status = StageStatus.FAILED, error = message)
                                } else {
                                    it
                                }
                            },
                        )
                    }
                    awaitRetry()
                    continue
                }
            }
            _state.update { it.copy(phase = BootstrapPhase.COMPLETE, activeStage = null) }
        } catch (cancelled: CancellationException) {
            // pause()/stopAll() already wrote the state; nothing to record.
            throw cancelled
        }
    }

    private suspend fun awaitResume() {
        val waiter = CompletableDeferred<Unit>()
        resumeWaiter = waiter
        waiter.await()
    }

    private suspend fun awaitRetry() {
        val waiter = CompletableDeferred<Unit>()
        retryWaiter = waiter
        waiter.await()
    }

    private fun markRunning(stage: BootstrapStage) {
        _state.update { s ->
            s.copy(
                phase = BootstrapPhase.RUNNING,
                activeStage = stage,
                error = null,
                stages = s.stages.map {
                    if (it.stage == stage) {
                        it.copy(
                            status = StageStatus.RUNNING,
                            error = null,
                            bytesCurrent = null,
                            bytesTotal = null,
                        )
                    } else {
                        it
                    }
                },
            )
        }
    }

    private suspend fun runStage(stage: BootstrapStage) = when (stage) {
        BootstrapStage.KERNEL_PROBE -> runKernelProbe()
        BootstrapStage.ENGINE_SETUP -> runEngineSetup()
        BootstrapStage.ROOTFS -> runRootfs()
        BootstrapStage.TOOLSET -> runToolset()
        BootstrapStage.AGENTS -> runAgents()
        BootstrapStage.SKILL -> runSkill()
        BootstrapStage.DESKTOP -> runDesktop()
        BootstrapStage.SELFTEST -> runSelftest()
    }

    // ----------------------------------------------------------------- stages

    private suspend fun runKernelProbe() {
        val facts = EngineProbe.collect(paths)
        val decision = decideEngine(facts)
        if (decision == EngineDecision.NONE) {
            throw IOException(
                "no usable container engine:\n" + engineMissingReasons(facts).joinToString("\n"),
            )
        }
        val engine = when (decision) {
            EngineDecision.SHROOT -> EngineChoice.SHROOT
            else -> EngineChoice.PROOT
        }
        store.recordEngine(engine)
        val kernel = System.getProperty("os.version") ?: "unknown"
        val versionLine = facts.shrootCliOutput.lineSequence().firstOrNull().orEmpty()
        setDetail(
            when (engine) {
                EngineChoice.SHROOT ->
                    "kernel $kernel ≥ 5.15, shroot --version ok (${versionLine.take(60)})"
                EngineChoice.PROOT ->
                    "kernel $kernel, PRoot binaries present — fallback engine selected"
            },
        )
        _state.update { it.copy(engine = engine) }
    }

    private suspend fun runEngineSetup() {
        when (requireEngine()) {
            EngineChoice.PROOT -> {
                copyRuntimeAssets()
                setDetail("PRoot helpers staged: libtalloc.so.2, libandroid-shmem.so.0")
            }
            EngineChoice.SHROOT -> {
                val missing = missingShrootHelpers(paths)
                if (missing.isNotEmpty()) {
                    throw IOException(
                        "APK is missing Shroot runtime helpers in nativeLibraryDir: " +
                            "$missing — scripts/fetch_native_libs.py did not run",
                    )
                }
                setDetail("probing shroot runtime (--probe, helpers from nativeLibraryDir)")
                val probe = probeShrootRuntime(paths)
                if (!probe.succeeded) {
                    // Graceful, visible downgrade: PRoot still delivers the sandbox.
                    store.recordEngine(EngineChoice.PROOT)
                    _state.update { it.copy(engine = EngineChoice.PROOT) }
                    copyRuntimeAssets()
                    setDetail(
                        "shroot --probe failed " +
                            "(${probe.output.lineSequence().firstOrNull() ?: "exit ${probe.exitCode}"}); " +
                            "downgraded to PRoot",
                    )
                } else {
                    setDetail("shroot --probe ok (${paths.nativeLibDir.name})")
                }
            }
        }
    }

    private suspend fun runRootfs() {
        val engine = requireEngine()
        val archive = download(SandboxAssets.UBUNTU_ROOTFS)
        when (engine) {
            EngineChoice.PROOT -> {
                setDetail("extracting Ubuntu rootfs (busybox tar)")
                val extract = execHost(
                    SandboxCommand.busyboxTarExtract(paths, archive, paths.rootfs).args,
                    timeoutMs = 20 * 60_000,
                )
                if (!File(paths.rootfs, "bin/sh").isFile) {
                    throw IOException(
                        "rootfs extraction incomplete (exit ${extract.exitCode}): " +
                            extract.output.take(800),
                    )
                }
                setDetail("rootfs ready at ${paths.rootfs.name} (bin/sh verified)")
            }
            EngineChoice.SHROOT -> {
                setDetail("importing rootfs into the shroot store")
                val runtime = paths.shrootRuntimeDir()
                val install = execHost(
                    listOf(
                        paths.shrootCli.absolutePath,
                        "--library", paths.shrootLibrary.absolutePath,
                        "--runtime", runtime.absolutePath,
                        "install", archive.absolutePath, "--rootfs",
                        "--name", SandboxCommand.ENV_NAME,
                    ),
                    timeoutMs = 20 * 60_000,
                    onLine = ::liveDetail,
                )
                if (!install.succeeded) {
                    // An interrupted earlier attempt may already have imported it.
                    val check = execHost(
                        listOf(
                            paths.shrootCli.absolutePath,
                            "--library", paths.shrootLibrary.absolutePath,
                            "--runtime", runtime.absolutePath,
                            "path", SandboxCommand.ENV_NAME,
                        ),
                        timeoutMs = 30_000,
                    )
                    if (!check.succeeded) {
                        throw IOException(
                            "shroot install failed (exit ${install.exitCode}): " +
                                install.output.take(1_200),
                        )
                    }
                    setDetail("environment '${SandboxCommand.ENV_NAME}' already imported")
                } else {
                    setDetail("rootfs imported into shroot store")
                }
            }
        }
    }

    private suspend fun runToolset() {
        val engine = requireEngine()
        val packages = SandboxAssets.CORE_PACKAGES + if (_state.value.buildPackEnabled) {
            listOf(SandboxAssets.BUILD_PACKAGES)
        } else {
            emptyList()
        }
        setDetail("apt-get install (${packages.size} packages)")
        val script = buildString {
            append("export DEBIAN_FRONTEND=noninteractive; ")
            append("apt-get update -qq && ")
            append("apt-get install -y -qq --no-install-recommends ")
            append(packages.joinToString(" "))
        }
        val install = runner().sh(engine, script, 20 * 60_000, ::liveDetail)
        if (!install.succeeded) {
            throw IOException(
                "apt-get failed (exit ${install.exitCode}): ${install.output.take(1_200)}",
            )
        }
        val verify = runner().sh(
            engine,
            "command -v node python3 git rg curl jq Xvfb openbox xdotool scrot >/dev/null " +
                "&& echo TOOLS_OK",
            60_000,
        )
        if (!verify.succeeded || "TOOLS_OK" !in verify.output) {
            throw IOException(
                "toolset verification failed (exit ${verify.exitCode}): ${verify.output.take(800)}",
            )
        }
        setDetail("${packages.size} packages installed and verified")
    }

    private suspend fun runAgents() {
        val engine = requireEngine()
        val spec =
            // npm `opencode` does not exist at this version — the CLI ships as
            // @opencode/cli (bin: opencode), verified against the registry.
            "@opencode/cli@${SandboxAssets.OPENCODE_VERSION} " +
            "@anthropic-ai/claude-code@${SandboxAssets.CLAUDE_CODE_VERSION}"
        setDetail("npm install -g $spec")
        val install = runner().sh(
            engine,
            "npm install -g $spec",
            10 * 60_000,
            ::liveDetail,
        )
        if (!install.succeeded) {
            throw IOException(
                "npm install failed (exit ${install.exitCode}): ${install.output.take(1_200)}",
            )
        }
        val verify = runner().sh(
            engine,
            "opencode --version && claude --version && echo AGENTS_OK",
            60_000,
        )
        if (!verify.succeeded || "AGENTS_OK" !in verify.output) {
            throw IOException(
                "agent CLI verification failed (exit ${verify.exitCode}): " +
                    verify.output.take(800),
            )
        }
        setDetail("OpenCode ${SandboxAssets.OPENCODE_VERSION} + Claude Code " +
            "${SandboxAssets.CLAUDE_CODE_VERSION} verified")
    }

    private suspend fun runSkill() {
        val engine = requireEngine()
        val script = """
            set -e
            cd /tmp
            npm pack unslop-anything@${SandboxAssets.UNSLOP_VERSION} >/dev/null
            mkdir -p ${SandboxAssets.SKILL_DIR}
            tar -xzf unslop-anything-${SandboxAssets.UNSLOP_VERSION}.tgz \
                -C ${SandboxAssets.SKILL_DIR} --strip-components=1
            test -f ${SandboxAssets.SKILL_RELATIVE_PATH}
            mkdir -p /root/.agents/skills /root/.claude/skills
            ln -sfn ${SandboxAssets.SKILL_DIR} /root/.agents/skills/unslop-anything
            ln -sfn ${SandboxAssets.SKILL_DIR} /root/.claude/skills/unslop-anything
            test -f /root/.agents/skills/unslop-anything/SKILL.md
            test -f /root/.claude/skills/unslop-anything/SKILL.md
            echo SKILL_OK
        """.trimIndent()
        setDetail("pre-seeding unslop-anything@${SandboxAssets.UNSLOP_VERSION} skill")
        val result = runner().sh(engine, script, 5 * 60_000, ::liveDetail)
        if (!result.succeeded || "SKILL_OK" !in result.output) {
            throw IOException(
                "skill pre-seed failed (exit ${result.exitCode}): ${result.output.take(1_200)}",
            )
        }
        setDetail("skill installed; ~/.agents/skills and ~/.claude/skills linked")
    }

    private suspend fun runDesktop() {
        val engine = requireEngine()
        setDetail("starting Xvfb :1 + openbox")
        supervisor.startDesktop(engine, runner())
        setDetail(supervisor.desktopDetail)
    }

    private suspend fun runSelftest() {
        val engine = requireEngine()
        val script = """
            set -e
            node --version >/dev/null
            python3 --version >/dev/null
            git --version >/dev/null
            rg --version >/dev/null
            jq --version >/dev/null
            opencode --version >/dev/null
            claude --version >/dev/null
            test -f ${SandboxAssets.SKILL_RELATIVE_PATH}
            test -f /root/.agents/skills/unslop-anything/SKILL.md
            test -S /tmp/.X11-unix/X1
            echo SELFTEST_OK
        """.trimIndent()
        setDetail("running boot self-test")
        val result = runner().sh(engine, script, 120_000)
        if (!result.succeeded || "SELFTEST_OK" !in result.output) {
            throw IOException(
                "boot self-test failed (exit ${result.exitCode}): ${result.output.take(1_200)}",
            )
        }
        if (!supervisor.desktopAlive()) {
            throw IOException("desktop supervisor processes are not alive after self-test")
        }
        setDetail("self-test passed: runtimes, agents, skill, X display")
    }

    // ------------------------------------------------------------------ shell

    /** Runs a one-shot command in the container, streaming output to the drawer. */
    fun runShell(command: String) {
        val engine = _state.value.engine ?: run {
            shellRing.append("-- engine not ready; start the bootstrap first --")
            return
        }
        val rootfsReady = _state.value.stageState(BootstrapStage.ROOTFS).status == StageStatus.DONE
        if (!rootfsReady) {
            shellRing.append("-- rootfs not ready yet --")
            return
        }
        shellRing.append("\$ $command")
        scope.launch {
            try {
                val process = startShellProcess(engine, command)
                val exit = process.waitFor()
                shellRing.append("[exit $exit]")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = technical(failure)
                Log.e(TAG, "shell failed", failure)
                shellRing.append("[error] $message")
            }
        }
    }

    private fun startShellProcess(engine: EngineChoice, command: String): Process {
        val container = when (engine) {
            EngineChoice.SHROOT ->
                SandboxCommand.shroot(paths, listOf("sh", "-c", command), paths.shrootRuntimeDir())
            EngineChoice.PROOT -> SandboxCommand.proot(paths, listOf("sh", "-c", command))
        }
        val process = container.processBuilder.start()
        synchronized(shellProcesses) { shellProcesses.add(process) }
        Thread {
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    shellRing.append(line)
                }
            } catch (_: IOException) {
                // Stream closed when the process exits or is destroyed.
            } finally {
                synchronized(shellProcesses) { shellProcesses.remove(process) }
            }
        }.apply { isDaemon = true; name = "sandbox-shell"; start() }
        return process
    }

    private fun killShellProcesses() {
        val processes = synchronized(shellProcesses) { shellProcesses.toList() }
        processes.forEach {
            if (it.isAlive) it.destroy()
            if (it.isAlive && !it.waitFor(2, TimeUnit.SECONDS)) it.destroyForcibly()
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun runner() = ContainerRunner(paths)

    private fun requireEngine(): EngineChoice =
        _state.value.engine
            ?: throw IOException("engine not decided yet (kernel probe incomplete)")

    private suspend fun download(asset: SandboxAssets.PinnedAsset): File {
        setDetail("downloading ${asset.fileName}")
        val result = downloader.fetch(asset.url, asset.sha256, asset.fileName) { current, total ->
            _state.update { state ->
                state.copy(
                    stages = state.stages.map {
                        if (it.stage == state.activeStage) {
                            it.copy(bytesCurrent = current, bytesTotal = total)
                        } else {
                            it
                        }
                    },
                )
            }
        }
        setDetail(
            if (result.alreadyComplete) {
                "${asset.fileName} verified (${Format.bytes(result.bytes)})"
            } else {
                "${asset.fileName} downloaded (${Format.bytes(result.bytes)})"
            },
        )
        return result.file
    }

    /** Copies the CI-staged libtalloc/libandroid-shmem assets into runtime-lib. */
    private fun copyRuntimeAssets() {
        val names = context.assets.list(RUNTIME_ASSETS_DIR).orEmpty()
        if (names.isEmpty()) {
            throw IOException(
                "APK is missing $RUNTIME_ASSETS_DIR assets — " +
                    "scripts/fetch_native_libs.py did not stage the PRoot runtime libraries",
            )
        }
        for (name in names) {
            val dest = File(paths.runtimeLib, name)
            context.assets.open("$RUNTIME_ASSETS_DIR/$name").use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
        }
        val required = listOf("libtalloc.so.2", "libandroid-shmem.so.0")
        val missing = required.filter { !File(paths.runtimeLib, it).isFile }
        if (missing.isNotEmpty()) {
            throw IOException("PRoot runtime libraries missing after staging: $missing")
        }
    }

    /** Blocking host execution with cancellation and timeout (busybox tar, shroot install). */
    private suspend fun execHost(
        command: List<String>,
        timeoutMs: Long,
        onLine: ((String) -> Unit)? = null,
    ): ExecResult = withContext(Dispatchers.IO) {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = StringBuilder()
        val drainer = Thread {
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    if (onLine != null) onLine(line)
                    if (output.length < 16_384) output.appendLine(line)
                }
            } catch (_: IOException) {
                // Destroyed process closes the stream; captured output stands.
            }
        }.apply { isDaemon = true; name = "sandbox-host-exec"; start() }
        try {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (process.isAlive && System.currentTimeMillis() < deadline) {
                process.waitFor(200, TimeUnit.MILLISECONDS)
                coroutineContext.ensureActive() // pause/stop destroys the process below
            }
            if (process.isAlive) {
                process.destroyForcibly()
                return@withContext ExecResult(
                    -1,
                    "host command timed out after ${timeoutMs}ms: ${command.joinToString(" ").take(200)}",
                )
            }
            drainer.join(2_000)
            ExecResult(process.exitValue(), output.toString().trim())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    private fun setDetail(message: String) {
        val stage = _state.value.activeStage ?: return
        _state.update { state ->
            state.copy(
                stages = state.stages.map {
                    if (it.stage == stage) it.copy(detail = message.take(240)) else it
                },
            )
        }
    }

    private fun liveDetail(line: String) {
        val now = System.currentTimeMillis()
        if (now - lastDetailAt < 150) return
        lastDetailAt = now
        setDetail(line.trim().take(240))
    }

    private fun technical(failure: Throwable): String {
        val message = failure.message?.takeIf { it.isNotBlank() }
            ?: failure::class.java.simpleName
        return "${failure::class.java.simpleName}: $message"
    }

    companion object {
        private const val TAG = "KubeDroidSandbox"
        private const val RUNTIME_ASSETS_DIR = "runtime"
    }
}
