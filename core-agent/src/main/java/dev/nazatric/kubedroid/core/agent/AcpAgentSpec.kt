package dev.nazatric.kubedroid.core.agent

import dev.nazatric.kubedroid.agent.acp.AcpAgentCapability

object AcpAgentSpec {
    val OPENCODE = AcpAgentCapability(
        agentId = AgentId("opencode"),
        supportsAcp = true,
        command = listOf("kubedroid-agent", "acp", "opencode"),
    )
    val GEMINI_CLI = AcpAgentCapability(
        agentId = AgentId("gemini-cli"),
        supportsAcp = true,
        command = listOf("kubedroid-agent", "acp", "gemini"),
    )
    val CLAUDE_CODE = AcpAgentCapability(
        agentId = AgentId("claude-code"),
        supportsAcp = false,
        command = emptyList(),
    )
    val CODEX = AcpAgentCapability(
        agentId = AgentId("codex"),
        supportsAcp = false,
        command = emptyList(),
    )

    val all = listOf(OPENCODE, CLAUDE_CODE, CODEX, GEMINI_CLI)
    val acpAgents = all.filter(AcpAgentCapability::supportsAcp)
    fun forAgent(id: AgentId): AcpAgentCapability = all.first { it.agentId == id }
}
