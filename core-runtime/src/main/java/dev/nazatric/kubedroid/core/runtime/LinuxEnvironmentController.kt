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
    private val installer = RootfsInstaller(appContext)
    private val preferences = appContext.getSharedPreferences("linux_environment", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var installJob: Job? = null
    private val mutableState = MutableStateFlow(
        LinuxEnvironmentState(
            selectedDistro = runCatching { LinuxDistro.valueOf(preferences.getString(KEY_SELECTED, LinuxDistro.UBUNTU.name)!!) }.getOrDefault(LinuxDistro.UBUNTU),
            installedDistro = installer.installedDistro(),
            useBasicShell = preferences.getBoolean(KEY_BASIC_SHELL, false),
        ),
    )
    override val state: StateFlow<LinuxEnvironmentState> = mutableState.asStateFlow()
    val installProgress: StateFlow<RootfsInstallProgress> = installer.progress

    init {
        scope.launch {
            installer.progress.collect { progress ->
                mutableState.value = mutableState.value.copy(progress = progress)
                if (progress is RootfsInstallProgress.READY) {
                    mutableState.value = mutableState.value.copy(installedDistro = progress.distro, useBasicShell = false)
                    preferences.edit().putBoolean(KEY_BASIC_SHELL, false).apply()
                }
            }
        }
    }

    override fun select(distro: LinuxDistro) {
        mutableState.value = mutableState.value.copy(selectedDistro = distro)
        preferences.edit().putString(KEY_SELECTED, distro.name).apply()
    }

    override fun useBasicShell() {
        mutableState.value = mutableState.value.copy(useBasicShell = true)
        preferences.edit().putBoolean(KEY_BASIC_SHELL, true).apply()
    }

    override fun useInstalledLinux() {
        if (mutableState.value.installedDistro == mutableState.value.selectedDistro) {
            mutableState.value = mutableState.value.copy(useBasicShell = false)
            preferences.edit().putBoolean(KEY_BASIC_SHELL, false).apply()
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
        mutableState.value = mutableState.value.copy(installedDistro = null, useBasicShell = false, progress = RootfsInstallProgress.IDLE)
        preferences.edit().putBoolean(KEY_BASIC_SHELL, false).apply()
    }

    fun launchSpec(): PtyLaunchSpec {
        val current = mutableState.value
        val workspace = File(appContext.filesDir, "workspace")
        if (current.useBasicShell || current.installedDistro == null) {
            return PtyLaunchSpec.localWorkspace(appContext.filesDir)
        }
        val distro = current.installedDistro
        val nativeLibraryDir = File(appContext.applicationInfo.nativeLibraryDir)
        val engine = LinuxEngineDetector.detect(Os.uname().release, nativeLibraryDir)
        return LinuxLaunchSpecBuilder.build(
            distro = distro,
            engine = engine,
            nativeLibraryDir = File(appContext.applicationInfo.nativeLibraryDir),
            rootfsDir = File(appContext.filesDir, "linux/${distro.name.lowercase()}"),
            workspaceDir = workspace,
            tmpDir = File(appContext.cacheDir, "proot-tmp").apply { mkdirs() },
        )
    }

    override fun close() {
        cancelInstall()
        scope.cancel()
    }

    companion object { private const val KEY_SELECTED = "selected_distro"; private const val KEY_BASIC_SHELL = "basic_shell" }
}
