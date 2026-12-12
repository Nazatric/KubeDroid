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
    private var lastDetailAt = 0L
    private val stagePreview = ArrayDeque<String>()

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
        // Device A6: devices that finished bootstrap BEFORE the final-stage
        // reclaim existed still carried the ~520 MB of pinned archives.
        // Any COMPLETE boot re-checks the download cache on every launch
        // (in-progress downloads only exist while RUNNING, so this is safe).
        if (phase == BootstrapPhase.COMPLETE) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    paths.downloads.listFiles()?.forEach { it.deleteRecursively() }
                }
            }
        }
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
            // One session owns every guest process — tearing it down
            // reaps Xvfb/openbox/serve/claude/shell children with it.
            GuestSession.stopActive()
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
        stagePreview.clear()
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
                            bytesRate = null,
                            progressFraction = null,
                            progressLabel = null,
                            startedAtMs = System.currentTimeMillis(),
                            preview = emptyList(),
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
                            extract.diagnostics(),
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
                                install.diagnostics(),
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
        val packageList = packages.joinToString(" ")

        setDetail("apt-get update")
        val update = runner().sh(
            engine,
            "export DEBIAN_FRONTEND=noninteractive; apt-get update -qq",
            10 * 60_000,
            ::liveDetail,
        )
        if (!update.succeeded) {
            throw IOException(
                "apt-get update failed (exit ${update.exitCode}): ${update.diagnostics()}",
            )
        }

        // Dry run first: exact package count becomes the determinate bar's
        // denominator (AptProgress parses the live lines against it).
        val simulation = runner().sh(
            engine,
            "apt-get -s --no-install-recommends install $packageList",
            5 * 60_000,
        )
        val total = AptProgress.simulateTotal(simulation.output)
        val parser = AptProgress.Parser(total)
        setDetail("apt-get install ($total packages, no recommends)")

        val install = runner().sh(
            engine = engine,
            script = "export DEBIAN_FRONTEND=noninteractive; " +
                "apt-get install -y -q --no-install-recommends $packageList",
            timeoutMs = 20 * 60_000,
            onLine = { line ->
                liveDetail(line)
                parser.onLine(line)?.let { snapshot ->
                    setAptProgress(
                        "${snapshot.current} / ${snapshot.total} packages · ${snapshot.phase}",
                        snapshot.fraction,
                    )
                }
            },
        )
        if (!install.succeeded) {
            throw IOException(
                "apt-get failed (exit ${install.exitCode}): ${install.diagnostics()}",
            )
        }

        val verify = runner().sh(
            engine,
            "command -v python3 git rg curl jq Xvfb openbox xdotool scrot zstd >/dev/null " +
                "&& echo TOOLS_OK",
            60_000,
        )
        if (!verify.succeeded || "TOOLS_OK" !in verify.output) {
            throw IOException(
                "toolset verification failed (exit ${verify.exitCode}): ${verify.diagnostics()}",
            )
        }

        // Node 22 LTS as the official ARM64 tarball — replaces Ubuntu's
        // nodejs/npm debs and their recommends chains (M4.5 hotfix).
        setDetail("downloading Node ${SandboxAssets.NODE_VERSION} (official linux-arm64 tarball)")
        val nodeArchive = download(SandboxAssets.NODE_ASSET)
        setDetail("extracting Node ${SandboxAssets.NODE_VERSION} into /usr/local")
        val extract = runner().feedFile(
            engine,
            listOf(
                "sh", "-c",
                "tar -xz -C /usr/local --strip-components=1 && echo NODE_OK",
            ),
            nodeArchive,
            10 * 60_000,
            ::liveDetail,
        )
        if (!extract.succeeded || "NODE_OK" !in extract.output) {
            throw IOException(
                "node extraction failed (exit ${extract.exitCode}): ${extract.diagnostics()}",
            )
        }
        val nodeCheck = runner().sh(
            engine,
            "node --version && npm --version && echo NODE_TOOLS_OK",
            60_000,
        )
        val nodeVersion = nodeCheck.output.lineSequence().firstOrNull { it.startsWith("v") }.orEmpty()
        if (!nodeCheck.succeeded || "NODE_TOOLS_OK" !in nodeCheck.output || !nodeVersion.startsWith("v22")) {
            throw IOException(
                "node verification failed (exit ${nodeCheck.exitCode}, got '$nodeVersion'): " +
                    nodeCheck.diagnostics(),
            )
        }
        setDetail("$total packages + Node $nodeVersion installed and verified")
    }

    private suspend fun runAgents() {
        val engine = requireEngine()

        // M4.5: no more `npm install -g` (25 minutes on device, opaque
        // failures). Both CLIs are official standalone native binaries,
        // downloaded host-side with byte progress + SHA-256 and piped
        // straight into the container's /usr/local/bin.
        setDetail("downloading OpenCode ${SandboxAssets.OPENCODE_VERSION} (standalone linux-arm64)")
        val opencodeArchive = download(SandboxAssets.OPENCODE_ASSET)
        setDetail("installing opencode → /usr/local/bin (archive layout resolved dynamically)")
        installArchive(
            engine = engine,
            archive = opencodeArchive,
            binaryName = "opencode",
            target = "/usr/local/bin/opencode",
            verifyCommand = "opencode --version",
            label = "opencode",
        )

        setDetail("downloading Claude Code ${SandboxAssets.CLAUDE_CODE_VERSION} (linux-arm64)")
        val claudeBinary = download(SandboxAssets.CLAUDE_ASSET)
        setDetail("installing claude → /usr/local/bin")
        // The pinned channel serves the raw ELF (Anthropic bootstrap.sh
        // downloads it directly); if it ever ships gzipped, extract the
        // archive dynamically instead of writing a gzip stream to disk.
        if (BootstrapScripts.looksGzip(claudeBinary)) {
            installArchive(
                engine = engine,
                archive = claudeBinary,
                binaryName = "claude",
                target = "/usr/local/bin/claude",
                verifyCommand = "claude --version",
                label = "claude",
            )
        } else {
            val claudeInstall = runner().feedFile(
                engine = engine,
                command = listOf(
                    "sh", "-c",
                    BootstrapScripts.rawBinaryInstallScript(
                        target = "/usr/local/bin/claude",
                        verifyCommand = "claude --version",
                    ),
                ),
                input = claudeBinary,
                timeoutMs = 15 * 60_000,
                onLine = ::liveDetail,
            )
            if (!claudeInstall.succeeded || "INSTALL_OK" !in claudeInstall.output) {
                throw IOException(
                    "claude install failed (exit ${claudeInstall.exitCode}): " +
                        claudeInstall.diagnostics(),
                )
            }
        }

        val verify = runner().sh(
            engine,
            "opencode --version && claude --version && echo AGENTS_OK",
            60_000,
        )
        if (!verify.succeeded || "AGENTS_OK" !in verify.output) {
            throw IOException(
                "agent CLI verification failed (exit ${verify.exitCode}): " +
                    verify.diagnostics(),
            )
        }
        setDetail("OpenCode ${SandboxAssets.OPENCODE_VERSION} + Claude Code " +
            "${SandboxAssets.CLAUDE_CODE_VERSION} verified")
    }

    private suspend fun runSkill() {
        val engine = requireEngine()
        // npm's unslop-anything tarball nests the skill under
        // skills/unslop-anything/ — the script locates SKILL.md dynamically
        // and links it into ~/.agents, ~/.config/opencode and ~/.claude.
        setDetail("pre-seeding unslop-anything@${SandboxAssets.UNSLOP_VERSION} skill")
        val result = runner().sh(engine, BootstrapScripts.skillScript(), 5 * 60_000, ::liveDetail)
        if (!result.succeeded || "SKILL_OK" !in result.output) {
            throw IOException(
                "skill pre-seed failed (exit ${result.exitCode}): ${result.diagnostics()}",
            )
        }
        setDetail("skill installed; ~/.agents, ~/.config/opencode and ~/.claude linked")
    }

    private suspend fun runDesktop() {
        val engine = requireEngine()
        // M6: from the Desktop stage on, exactly ONE engine exec exists —
        // the guest session multiplexer that owns Xvfb, serve, claude,
        // probes and the raw shell (concurrent execs hit errno=16).
        GuestSession.start(paths, engine)
        setDetail("starting Xvfb :1 ${SandboxSupervisor.DESKTOP_GEOMETRY} + openbox")
        supervisor.startDesktop(engine, runner())
        setDetail(supervisor.desktopDetail)
    }

    /**
     * Workspace entry / service restart: make sure the single session and
     * the desktop are alive without re-running bootstrap stages. Skipped
     * while a bootstrap job is mid-flight (its Desktop stage starts the
     * session itself).
     */
    /**
     * P1.5: every guard reports WHY it cannot bring the session/desktop
     * up (device: Start Desktop did nothing, no error anywhere).
     */
    suspend fun ensureRuntimeSession(): Result<Unit> {
        val engine = _state.value.engine ?: return Result.failure(
            IllegalStateException(
                "sandbox engine is not decided yet — bootstrap still starting " +
                    "(phase=${_state.value.phase})",
            ),
        )
        if (pipelineJob?.isActive == true) {
            return Result.failure(
                IllegalStateException(
                    "bootstrap self-test is still running — the desktop starts with it, " +
                        "retry in a moment",
                ),
            )
        }
        val rootfsDone = _state.value.stageState(BootstrapStage.ROOTFS).status == StageStatus.DONE
        if (!rootfsDone) {
            return Result.failure(
                IllegalStateException(
                    "root filesystem is not ready yet — wait for bootstrap to finish",
                ),
            )
        }
        return runCatching {
            GuestSession.start(paths, engine)
            if (!supervisor.desktopAlive()) {
                supervisor.startDesktop(engine, runner())
            }
        }
    }

    private suspend fun runSelftest() {
        val engine = requireEngine()
        // A retry after a service restart finds the session/desktop gone —
        // revive them before probing (stages stay checkpointed).
        GuestSession.start(paths, engine)
        if (!supervisor.desktopAlive()) {
            setDetail("desktop not running — restarting Xvfb :1")
            supervisor.startDesktop(engine, runner())
        }
        // Runtimes + agent CLIs + skill links + X display, then the two
        // live probes (host MCP loopback + bounded opencode serve boot).
        // Every wait inside the script is capped; timeout stays generous.
        setDetail("running boot self-test (runtimes, MCP, serve, skill, X)")
        val result = runner().sh(engine, BootstrapScripts.selftestScript(), 5 * 60_000)
        if (!result.succeeded || "SELFTEST_OK" !in result.output) {
            throw IOException(
                "boot self-test failed (exit ${result.exitCode}): ${result.diagnostics()}",
            )
        }
        if (!supervisor.desktopAlive()) {
            throw IOException("desktop supervisor processes are not alive after self-test")
        }
        // All 7 stages verified: the pinned bootstrap archives (~520 MB on
        // device) are disposable — reclaim them now instead of leaving the
        // download cache forever (M6 storage fix).
        runCatching {
            paths.downloads.listFiles()?.forEach { it.deleteRecursively() }
        }
        setDetail("self-test passed: runtimes, agents, host MCP, opencode serve, skill, X display")
    }

    /**
     * Archive install in two phases: unpack + `find` candidates (phase 1,
     * piped bytes), then host-side layout resolution and `install -m 0755`
     * (phase 2). Unrecognized layouts fail with a full directory listing —
     * never with a hardcoded path guess (M6: the pinned OpenCode asset
     * extracts at the archive root, npm-style archives nest package/bin).
     */
    private suspend fun installArchive(
        engine: EngineChoice,
        archive: File,
        binaryName: String,
        target: String,
        verifyCommand: String,
        label: String,
    ) {
        val extract = runner().feedFile(
            engine = engine,
            command = listOf(
                "sh", "-c",
                BootstrapScripts.extractCandidatesScript(binaryName),
            ),
            input = archive,
            timeoutMs = 15 * 60_000,
            onLine = ::liveDetail,
        )
        if (!extract.succeeded) {
            throw IOException(
                "$label archive extraction failed (exit ${extract.exitCode}): " +
                    extract.diagnostics(),
            )
        }
        val lines = extract.output.lines()
        val dir = lines.firstOrNull { it.startsWith("DIR=") }
            ?.removePrefix("DIR=")?.trim()
            ?: throw IOException(
                "$label archive extraction produced no temp dir: ${extract.diagnostics()}",
            )
        val candidates = lines.filter { it.startsWith("$dir/") }
        val binary = BootstrapScripts.resolveExecutable(dir, binaryName, candidates)
        if (binary == null) {
            val listing = runner().sh(engine, BootstrapScripts.listArchiveScript(dir), 30_000)
            throw IOException(
                "$label archive layout not recognized — no $binaryName inside $dir. " +
                    "Archive listing:\n${listing.output.trim()}",
            )
        }
        val install = runner().sh(
            engine,
            BootstrapScripts.installExecutableScript(dir, binary, target, verifyCommand),
            5 * 60_000,
            ::liveDetail,
        )
        if (!install.succeeded || "INSTALL_OK" !in install.output) {
            throw IOException(
                "$label install failed (exit ${install.exitCode}): ${install.diagnostics()}",
            )
        }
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
                // Routed through the single guest session when it is up;
                // direct (lease-serialized) before the Desktop stage.
                val result = runner().sh(
                    engine = engine,
                    script = command,
                    timeoutMs = 0L,
                    onLine = { line -> shellRing.append(line) },
                )
                shellRing.append("[exit ${result.exitCode}]")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = technical(failure)
                Log.e(TAG, "shell failed", failure)
                shellRing.append("[error] $message")
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun runner() = ContainerRunner(paths)

    private fun requireEngine(): EngineChoice =
        _state.value.engine
            ?: throw IOException("engine not decided yet (kernel probe incomplete)")

    private suspend fun download(asset: SandboxAssets.PinnedAsset): File {
        setDetail("downloading ${asset.fileName}")
        val rate = DownloadRate()
        val result = downloader.fetch(asset.url, asset.sha256, asset.fileName) { current, total ->
            val bytesPerSecond = rate.sample(current, System.currentTimeMillis())
            _state.update { state ->
                state.copy(
                    stages = state.stages.map {
                        if (it.stage == state.activeStage) {
                            it.copy(
                                bytesCurrent = current,
                                bytesTotal = total,
                                bytesRate = bytesPerSecond ?: it.bytesRate,
                            )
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
        val tail = OutputTail.Ring()
        val drainer = Thread {
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    if (onLine != null) onLine(line)
                    tail.offer(line)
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
                    tail.render(),
                )
            }
            drainer.join(2_000)
            ExecResult(process.exitValue(), output.toString().trim(), tail.render())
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

    /** Determinate apt progress: package-count fraction + human label. */
    private fun setAptProgress(label: String, fraction: Float) {
        val stage = _state.value.activeStage ?: return
        _state.update { state ->
            state.copy(
                stages = state.stages.map {
                    if (it.stage == stage) {
                        it.copy(progressFraction = fraction, progressLabel = label)
                    } else {
                        it
                    }
                },
            )
        }
    }

    private fun liveDetail(line: String) {
        val trimmed = line.trim()
        if (trimmed.isNotEmpty()) {
            // Rolling3-line preview shown under the progress bar; survives
            // the detail throttle so the block never goes blank mid-stage.
            stagePreview.addLast(trimmed.take(160))
            while (stagePreview.size > PREVIEW_LINES) stagePreview.removeFirst()
        }
        val now = System.currentTimeMillis()
        if (now - lastDetailAt < 150) return
        lastDetailAt = now
        setDetailAndPreview(trimmed)
    }

    private fun setDetailAndPreview(detail: String) {
        val stage = _state.value.activeStage ?: return
        val preview = stagePreview.toList()
        _state.update { state ->
            state.copy(
                stages = state.stages.map {
                    if (it.stage == stage) {
                        it.copy(detail = detail.take(240), preview = preview)
                    } else {
                        it
                    }
                },
            )
        }
    }

    private fun technical(failure: Throwable): String {
        val message = failure.message?.takeIf { it.isNotBlank() }
            ?: failure::class.java.simpleName
        return "${failure::class.java.simpleName}: $message"
    }

    companion object {
        private const val TAG = "KubeDroidSandbox"
        private const val RUNTIME_ASSETS_DIR = "runtime"

        /** Live output lines kept in the stage preview under the bar. */
        private const val PREVIEW_LINES = 3
    }
}
