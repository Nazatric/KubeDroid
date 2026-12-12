package ai.kubedroid.core.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * P1.3 (device video_2 00:00): `vault.set()` alone never reaches a
 * RUNNING `opencode serve` — `providerEnv` is baked into the container
 * environment at boot, so a Gemini key saved while the server was up
 * could never make the `Gemini (API)` models appear (`This engine
 * reported no models`). The Providers dialog emits [keysChanged] after
 * ANY vault mutation (save, blank-delete, profile write, custom
 * baseUrl); WorkspaceViewModel collects it and restarts the OpenCode
 * serve so the new env — and the new model list — land immediately.
 */
object ProviderKeyEvents {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /** Hot flow: collectors only see emissions after they subscribe. */
    val events = _events.asSharedFlow()

    fun keysChanged() {
        _events.tryEmit(Unit)
    }
}
