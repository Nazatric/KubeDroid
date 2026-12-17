package dev.nazatric.kubedroid.core.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface RuntimeController {
    val snapshot: StateFlow<RuntimeSnapshot>
    fun connectIfRunning()
    fun start()
    fun stop()
    fun setKeepAwake(enabled: Boolean)
    fun updateSessionCount(count: Int)
}

class NoOpRuntimeController : RuntimeController {
    private val mutableSnapshot = MutableStateFlow(RuntimeSnapshot())
    override val snapshot: StateFlow<RuntimeSnapshot> = mutableSnapshot
    override fun connectIfRunning() = Unit
    override fun start() = Unit
    override fun stop() = Unit
    override fun setKeepAwake(enabled: Boolean) = Unit
    override fun updateSessionCount(count: Int) = Unit
}
