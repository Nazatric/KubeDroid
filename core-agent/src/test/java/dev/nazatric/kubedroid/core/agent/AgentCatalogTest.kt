package dev.nazatric.kubedroid.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCatalogTest {
    @Test fun catalogContainsOnlyThePhaseSixAgents() {
        assertEquals(setOf("opencode", "claude-code", "codex", "gemini-cli"), AgentCatalog.all.map { it.id.value }.toSet())
        assertTrue(AgentCatalog.all.any { it.name == "OpenCode" })
    }

    @Test fun eachAgentHasSeparateXdgDirectoriesAndSharedWorkspace() {
        AgentCatalog.all.forEach { agent ->
            val environment = AgentCatalog.isolatedEnvironment(agent)
            assertEquals(3, environment.size)
            assertTrue(environment.values.all { it.startsWith("/root/.kubedroid/agents/${agent.id.value}/") })
            val command = AgentCatalog.terminalCommand(agent, agent.launchCommand)
            assertTrue(command.contains("cd /workspace"))
            assertTrue(command.contains("XDG_CONFIG_HOME"))
            assertFalse(command.contains("API_KEY="))
        }
    }

    @Test fun acpCapabilitiesAreLimitedToOpenCodeAndGemini() {
        assertTrue(AcpAgentSpec.forAgent(AgentId("opencode")).supportsAcp)
        assertTrue(AcpAgentSpec.forAgent(AgentId("gemini-cli")).supportsAcp)
        assertFalse(AcpAgentSpec.forAgent(AgentId("claude-code")).supportsAcp)
        assertFalse(AcpAgentSpec.forAgent(AgentId("codex")).supportsAcp)
    }

    @Test fun identifiersRejectPathTraversal() {
        assertFalse(runCatching { AgentId("../other") }.isSuccess)
    }
}
