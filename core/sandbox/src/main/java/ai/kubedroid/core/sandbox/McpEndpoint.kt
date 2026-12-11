package ai.kubedroid.core.sandbox

/**
 * Loopback MCP endpoint published by the embedded host server
 * (`:core:mcp-server`). Lives in `:core:sandbox` so both the adapters
 * (env injection into OpenCode/Claude launches) and the server module can
 * see it without a dependency cycle. Token is per-boot cryptographic
 * randomness — [token] is null until the server starts.
 */
object McpEndpoint {

    const val PORT = 8787
    const val PATH = "/mcp"
    const val URL_ENV = "KUBEDROID_MCP_URL"
    const val TOKEN_ENV = "KUBEDROID_MCP_TOKEN"

    @Volatile
    var url: String? = null
        private set

    @Volatile
    var token: String? = null
        private set

    fun publish(token: String) {
        this.token = token
        this.url = "http://127.0.0.1:$PORT$PATH"
    }

    fun clear() {
        token = null
        url = null
    }

    /** Env pair to pass into container launches; empty when not serving. */
    fun launchEnv(): Map<String, String> {
        val t = token ?: return emptyMap()
        val u = url ?: return emptyMap()
        return mapOf(URL_ENV to u, TOKEN_ENV to t)
    }
}
