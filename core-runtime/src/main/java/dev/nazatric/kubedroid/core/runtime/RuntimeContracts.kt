package dev.nazatric.kubedroid.core.runtime

import kotlinx.coroutines.flow.StateFlow

enum class RuntimeStatus { NotInstalled, Installing, Ready, Stopped, Failed }

interface RuntimeEngine {
    val status: StateFlow<RuntimeStatus>
    suspend fun start()
    suspend fun stop()
}
