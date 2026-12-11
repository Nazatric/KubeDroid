package ai.kubedroid.core.common

import kotlinx.serialization.json.Json

/**
 * Single JSON configuration for every wire format in the app (OpenCode HTTP,
 * Claude stream-json, MCP payloads, config mirrors). Unknown keys are always
 * tolerated — engine servers add fields across releases and a dropped session
 * over one extra key would be a self-inflicted outage.
 */
object KubeJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = false
        explicitNulls = false
    }
}
