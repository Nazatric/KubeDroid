package dev.nazatric.kubedroid.core.agent

@JvmInline
value class AgentId(val value: String) {
    init { require(value.matches(Regex("[a-z0-9-]+"))) }
}

data class CodingAgent(
    val id: AgentId,
    val wrapperId: String,
    val name: String,
    val badge: String? = null,
    val shortDescription: String,
    val binaryName: String,
    val installCommand: String,
    val uninstallCommand: String,
    val loginCommand: String,
    val launchCommand: String,
)

object AgentCatalog {
    val all: List<CodingAgent> = listOf(
        CodingAgent(
            id = AgentId("opencode"),
            wrapperId = "opencode",
            name = "OpenCode",
            badge = "Recommended",
            shortDescription = "Open-source agent for any model",
            binaryName = "opencode",
            installCommand = "npm install -g opencode-ai",
            uninstallCommand = "npm uninstall -g opencode-ai",
            loginCommand = "opencode auth login",
            launchCommand = "opencode",
        ),
        CodingAgent(
            id = AgentId("claude-code"),
            wrapperId = "claude",
            name = "Claude Code",
            shortDescription = "Anthropic coding agent",
            binaryName = "claude",
            installCommand = "npm install -g @anthropic-ai/claude-code",
            uninstallCommand = "npm uninstall -g @anthropic-ai/claude-code",
            loginCommand = "claude",
            launchCommand = "claude",
        ),
        CodingAgent(
            id = AgentId("codex"),
            wrapperId = "codex",
            name = "Codex",
            shortDescription = "OpenAI coding agent",
            binaryName = "codex",
            installCommand = "npm install -g @openai/codex",
            uninstallCommand = "npm uninstall -g @openai/codex",
            loginCommand = "codex login",
            launchCommand = "codex",
        ),
        CodingAgent(
            id = AgentId("gemini-cli"),
            wrapperId = "gemini",
            name = "Gemini CLI",
            shortDescription = "Google coding agent",
            binaryName = "gemini",
            installCommand = "npm install -g @google/gemini-cli",
            uninstallCommand = "npm uninstall -g @google/gemini-cli",
            loginCommand = "gemini",
            launchCommand = "gemini",
        ),
    )

    fun get(id: AgentId): CodingAgent = all.first { it.id == id }

    fun isolatedEnvironment(agent: CodingAgent): Map<String, String> {
        val root = "/root/.kubedroid/agents/${agent.id.value}"
        return mapOf(
            "XDG_CONFIG_HOME" to "$root/config",
            "XDG_DATA_HOME" to "$root/data",
            "XDG_CACHE_HOME" to "$root/cache",
        )
    }

    /** Commands contain no provider secrets; those arrive through the Linux process environment. */
    fun terminalCommand(agent: CodingAgent, command: String): String {
        require(command in setOf(agent.installCommand, agent.uninstallCommand, agent.loginCommand, agent.launchCommand))
        return withEnvironment(agent, command)
    }

    fun installCommand(agent: CodingAgent, npmAvailable: Boolean): String = withEnvironment(
        agent,
        if (npmAvailable) agent.installCommand else "kubedroid-setup-tools && ${agent.installCommand}",
    )

    private fun withEnvironment(agent: CodingAgent, command: String): String {
        val environment = isolatedEnvironment(agent).entries.joinToString("; ") { (key, value) -> "export $key='$value'" }
        val directories = isolatedEnvironment(agent).values.joinToString(" ") { "'$it'" }
        return "mkdir -p $directories && $environment && cd /workspace && $command"
    }
}
