package dev.nazatric.kubedroid.agent.acp

import dev.nazatric.kubedroid.core.agent.AgentId

data class AcpAgentCapability(
    val agentId: AgentId,
    val supportsAcp: Boolean,
    val command: List<String>,
)
