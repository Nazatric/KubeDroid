package dev.nazatric.kubedroid.core.agent

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A probe must confirm the binary in the active Linux environment before enabling actions. */
fun interface AgentInstallProbe {
    suspend fun isInstalled(agent: CodingAgent): Boolean
}

enum class AgentInstallStatus { CHECKING, NOT_INSTALLED, INSTALLED, ERROR }

class AgentManager(
    private val scope: CoroutineScope,
    private val probe: AgentInstallProbe,
) {
    private val mutableStatuses = MutableStateFlow(AgentCatalog.all.associate { it.id to AgentInstallStatus.CHECKING })
    val statuses: StateFlow<Map<AgentId, AgentInstallStatus>> = mutableStatuses.asStateFlow()
    private var refreshJob: Job? = null

    @Synchronized
    fun refresh(): Job {
        refreshJob?.takeIf { it.isActive }?.let { return it }
        mutableStatuses.value = AgentCatalog.all.associate { it.id to AgentInstallStatus.CHECKING }
        return scope.launch {
            AgentCatalog.all.forEach { agent ->
                val status = runCatching { probe.isInstalled(agent) }
                    .fold(
                        onSuccess = { installed -> if (installed) AgentInstallStatus.INSTALLED else AgentInstallStatus.NOT_INSTALLED },
                        onFailure = { AgentInstallStatus.ERROR },
                    )
                mutableStatuses.value = mutableStatuses.value + (agent.id to status)
            }
        }.also { refreshJob = it }
    }

    fun invalidate(agent: CodingAgent) {
        mutableStatuses.value = mutableStatuses.value + (agent.id to AgentInstallStatus.CHECKING)
    }
}
