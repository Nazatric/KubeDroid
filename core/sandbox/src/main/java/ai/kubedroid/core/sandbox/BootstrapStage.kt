package ai.kubedroid.core.sandbox

/**
 * The eight bootstrap stages, executed in declaration order. Each stage is
 * resumable: completion is checkpointed in DataStore, interrupted downloads
 * keep their partial files, and a failed stage can be retried in place.
 */
enum class BootstrapStage(val id: String) {
    /** Kernel gate + real executions of the shipped engine binaries. */
    KERNEL_PROBE("kernel_probe"),

    /** Download + extract the Shroot runtime; confirm with `shroot --probe`. */
    ENGINE_SETUP("engine_setup"),

    /** Download the pinned Ubuntu ARM64 rootfs and import/extract it. */
    ROOTFS("rootfs"),

    /** apt: nodejs, python3, git, ripgrep, curl, jq, xvfb, openbox, ... */
    TOOLSET("toolset"),

    /** Global npm install of OpenCode and Claude Code at pinned versions. */
    AGENTS("agents"),

    /** Pre-seed unslop-anything under /root/.sandbox-shared/skills. */
    SKILL("skill"),

    /** Xvfb :1 + openbox headless supervisor. */
    DESKTOP("desktop"),

    /** End-to-end checks: runtimes, agents, skill, X socket. */
    SELFTEST("selftest");

    companion object {
        fun fromId(id: String): BootstrapStage? = entries.firstOrNull { it.id == id }
    }
}

enum class StageStatus { PENDING, RUNNING, PAUSED, DONE, FAILED }

/** Immutable per-stage UI state (stable keys for LazyColumn). */
data class StageUiState(
    val stage: BootstrapStage,
    val status: StageStatus = StageStatus.PENDING,
    val bytesCurrent: Long? = null,
    val bytesTotal: Long? = null,
    val detail: String? = null,
    val error: String? = null,
)

enum class BootstrapPhase { IDLE, RUNNING, PAUSED, FAILED, COMPLETE }

/**
 * The single observable snapshot the bootstrapper UI renders. Immutable so
 * recomposition stays cheap (M2 120 FPS discipline).
 */
data class SandboxUiState(
    val phase: BootstrapPhase = BootstrapPhase.IDLE,
    val engine: EngineChoice? = null,
    val stages: List<StageUiState> = BootstrapStage.entries.map { StageUiState(it) },
    val activeStage: BootstrapStage? = null,
    val error: String? = null,
    val buildPackEnabled: Boolean = false,
    val shellOpen: Boolean = false,
) {
    fun stageState(stage: BootstrapStage): StageUiState =
        stages.first { it.stage == stage }

    val activeProgress: Float
        get() {
            val active = activeStage ?: return 0f
            val state = stageState(active)
            val total = state.bytesTotal ?: return 0f
            if (total <= 0) return 0f
            return ((state.bytesCurrent ?: 0).toFloat() / total).coerceIn(0f, 1f)
        }

    val activeBytesCurrent: Long? get() = activeStage?.let { stageState(it).bytesCurrent }
    val activeBytesTotal: Long? get() = activeStage?.let { stageState(it).bytesTotal }
}
