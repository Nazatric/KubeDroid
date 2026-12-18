package dev.nazatric.kubedroid.core.runtime

import android.content.Context
import android.system.Os
import dev.nazatric.kubedroid.core.terminal.PtyLaunchSpec
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LinuxEnvironmentState(
    val selectedDistro: LinuxDistro = LinuxDistro.UBUNTU,
    val installedDistro: LinuxDistro? = null,
    val activeDistro: LinuxDistro? = null,
    val useBasicShell: Boolean = false,
    val progress: RootfsInstallProgress = RootfsInstallProgress.IDLE,
)

interface LinuxEnvironmentControl {
    val state: StateFlow<LinuxEnvironmentState>
    fun select(distro: LinuxDistro)
    fun useBasicShell()
    fun useInstalledLinux()
    fun startInstall()
    fun cancelInstall()
    fun resetLinux()
}

/** App-facing Linux setup state; owns install work, selection, and terminal launch-spec decisions. */
class LinuxEnvironmentController(context: Context) : LinuxEnvironmentControl, AutoCloseable {
    private val appContext = context.applicationContext
    @Volatile private var activeProjectDirectory: File? = null
    private val installer = RootfsInstaller(appContext)
    private val preferences = appContext.getSharedPreferences("linux_environment", Context.MODE_PRIVATE)
    private val installedAtStart = installer.installedDistro()
    private val basicShellAtStart = preferences.getBoolean(KEY_BASIC_SHELL, false)
    private val activeDistroAtStart = runCatching { LinuxDistro.valueOf(preferences.getString(KEY_ACTIVE_DISTRO, "") ?: "") }
        .getOrNull()?.takeIf { !basicShellAtStart && File(appContext.filesDir, "linux/${it.name.lowercase()}").isDirectory }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var installJob: Job? = null
    private val mutableState = MutableStateFlow(
        LinuxEnvironmentState(
            selectedDistro = runCatching { LinuxDistro.valueOf(preferences.getString(KEY_SELECTED, LinuxDistro.UBUNTU.name)!!) }.getOrDefault(LinuxDistro.UBUNTU),
            installedDistro = installedAtStart,
            activeDistro = activeDistroAtStart,
            useBasicShell = basicShellAtStart,
        ),
    )
    override val state: StateFlow<LinuxEnvironmentState> = mutableState.asStateFlow()
    val installProgress: StateFlow<RootfsInstallProgress> = installer.progress

    init {
        scope.launch {
            installer.progress.collect { progress ->
                mutableState.value = mutableState.value.copy(progress = progress)
                if (progress is RootfsInstallProgress.READY) {
                    mutableState.value = mutableState.value.copy(installedDistro = progress.distro)
                }
            }
        }
    }

    override fun select(distro: LinuxDistro) {
        mutableState.value = mutableState.value.copy(selectedDistro = distro)
        preferences.edit().putString(KEY_SELECTED, distro.name).apply()
    }

    override fun useBasicShell() {
        mutableState.value = mutableState.value.copy(useBasicShell = true, activeDistro = null)
        preferences.edit().putBoolean(KEY_BASIC_SHELL, true).remove(KEY_ACTIVE_DISTRO).apply()
    }

    override fun useInstalledLinux() {
        val current = mutableState.value
        if (current.installedDistro == current.selectedDistro) {
            mutableState.value = current.copy(useBasicShell = false, activeDistro = current.selectedDistro)
            preferences.edit().putBoolean(KEY_BASIC_SHELL, false).putString(KEY_ACTIVE_DISTRO, current.selectedDistro.name).apply()
        }
    }

    override fun startInstall() {
        installJob?.cancel()
        val distro = mutableState.value.selectedDistro
        installJob = scope.launch { installer.install(distro) }
    }

    override fun cancelInstall() {
        installJob?.cancel()
        installJob = null
        mutableState.value = mutableState.value.copy(progress = RootfsInstallProgress.IDLE)
    }

    override fun resetLinux() {
        cancelInstall()
        installer.reset()
        mutableState.value = mutableState.value.copy(installedDistro = null, activeDistro = null, useBasicShell = false, progress = RootfsInstallProgress.IDLE)
        preferences.edit().putBoolean(KEY_BASIC_SHELL, false).remove(KEY_ACTIVE_DISTRO).apply()
    }

    fun setActiveProjectDirectory(directory: File?) {
        activeProjectDirectory = directory?.canonicalFile?.takeIf { it.isDirectory }
    }

    fun launchSpec(environment: Map<String, String> = emptyMap()): PtyLaunchSpec {
        val workspace = activeProjectDirectory?.takeIf { it.isDirectory } ?: File(appContext.filesDir, "workspace")
        return buildLaunchSpec(workspace, environment)
    }

    fun commandSpec(command: String, workspaceDirectory: File, environment: Map<String, String> = emptyMap()): PtyLaunchSpec {
        require(command.isNotBlank() && command.length <= 8_192) { "Command is too long" }
        val current = mutableState.value
        require(!current.useBasicShell) { "Install Linux to run project commands" }
        val distro = current.activeDistro ?: error("Select a Linux system first")
        installer.refreshTools(distro)
        LinuxRuntimeScriptsSynchronizer.syncWorkspace(workspaceDirectory, distro)
        val nativeLibraryDir = File(appContext.applicationInfo.nativeLibraryDir)
        return LinuxLaunchSpecBuilder.build(
            distro = distro,
            engine = LinuxEngineDetector.detect(Os.uname().release, nativeLibraryDir),
            nativeLibraryDir = nativeLibraryDir,
            rootfsDir = File(appContext.filesDir, "linux/${distro.name.lowercase()}"),
            workspaceDir = workspaceDirectory,
            tmpDir = File(appContext.cacheDir, "proot-tmp").apply { mkdirs() },
            command = listOf("/bin/sh", "-lc", command),
            commandEnvironment = environment,
        )
    }

    private fun buildLaunchSpec(workspace: File, environment: Map<String, String> = emptyMap()): PtyLaunchSpec {
        val current = mutableState.value
        val distro = current.activeDistro
        if (current.useBasicShell || distro == null) {
            return PtyLaunchSpec.localWorkspace(appContext.filesDir, workingDirectory = workspace)
        }
        installer.refreshTools(distro)
        LinuxRuntimeScriptsSynchronizer.syncWorkspace(workspace, distro)
        val nativeLibraryDir = File(appContext.applicationInfo.nativeLibraryDir)
        val engine = LinuxEngineDetector.detect(Os.uname().release, nativeLibraryDir)
        return LinuxLaunchSpecBuilder.build(
            distro = distro,
            engine = engine,
            nativeLibraryDir = nativeLibraryDir,
            rootfsDir = File(appContext.filesDir, "linux/${distro.name.lowercase()}"),
            workspaceDir = workspace,
            tmpDir = File(appContext.cacheDir, "proot-tmp").apply { mkdirs() },
            commandEnvironment = if (engine == LinuxEngineType.FALLBACK_SHELL) emptyMap() else environment,
        )
    }

    override fun close() {
        cancelInstall()
        scope.cancel()
    }

    companion object {
        private const val KEY_SELECTED = "selected_distro"
        private const val KEY_BASIC_SHELL = "basic_shell"
        private const val KEY_ACTIVE_DISTRO = "active_distro"
    }
}
