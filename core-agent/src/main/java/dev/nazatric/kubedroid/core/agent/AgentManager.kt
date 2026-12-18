package dev.nazatric.kubedroid.core.agent

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AgentBatchCheckResult(val success: Boolean, val output: String)

/** One bounded shell call reports every installed agent as `binary=1` or `binary=0`. */
fun interface AgentInstallProbe {
    suspend fun checkAll(): AgentBatchCheckResult
}

enum class AgentInstallStatus { CHECKING, NOT_INSTALLED, INSTALLED, ERROR }

object AgentManagerBatchCheck {
    fun parse(success: Boolean, output: String): Map<AgentId, AgentInstallStatus> {
        val agents = AgentCatalog.all
        if (!success) return agents.associate { it.id to AgentInstallStatus.ERROR }
        val values = mutableMapOf<String, Boolean>()
        val invalid = mutableSetOf<String>()
        output.lineSequence().filter(String::isNotBlank).forEach { line ->
            val match = RESULT_LINE.matchEntire(line.trim())
            if (match == null) {
                invalid += line.substringBefore('=').trim()
            } else {
                val binary = match.groupValues[1]
                if (values.put(binary, match.groupValues[2] == "1") != null) invalid += binary
            }
        }
        return agents.associate { agent ->
            val value = values[agent.binaryName]
            val status = when {
                agent.binaryName in invalid || value == null -> AgentInstallStatus.ERROR
                value -> AgentInstallStatus.INSTALLED
                else -> AgentInstallStatus.NOT_INSTALLED
            }
            agent.id to status
        }
    }

    private val RESULT_LINE = Regex("([a-z0-9_-]+)=([01])")
}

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
        val previous = mutableStatuses.value
        return scope.launch {
            val result = runCatching { probe.checkAll() }
                .fold(
                    onSuccess = { AgentManagerBatchCheck.parse(it.success, it.output) },
                    onFailure = { AgentCatalog.all.associate { agent ->
                        agent.id to (previous[agent.id]?.takeUnless { status -> status == AgentInstallStatus.CHECKING || status == AgentInstallStatus.ERROR }
                            ?: AgentInstallStatus.ERROR)
                    } },
                )
            mutableStatuses.value = result.mapValues { (agentId, status) ->
                if (status == AgentInstallStatus.ERROR) {
                    previous[agentId]?.takeUnless { it == AgentInstallStatus.CHECKING || it == AgentInstallStatus.ERROR } ?: status
                } else status
            }
        }.also { refreshJob = it }
    }

    fun invalidate(agent: CodingAgent) {
        mutableStatuses.value = mutableStatuses.value + (agent.id to AgentInstallStatus.CHECKING)
    }
}
