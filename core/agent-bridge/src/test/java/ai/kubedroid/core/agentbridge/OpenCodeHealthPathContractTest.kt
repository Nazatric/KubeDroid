package ai.kubedroid.core.agentbridge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.6 device contract (POCO X7 Pro, `opencode serve v2.5.1`): the boot
 * health probe used `/global/health`, which does NOT exist in the pinned
 * CLI's `openapi.json` — the SPA catch-all answered `200 text/html`
 * unprefixed and the API router `404` under `/api`, so boot died with
 * `health probe failed after 89 tries` while the server was healthy.
 *
 * These tests pin [OpenCodeProtocol.healthProbePaths] against the
 * TRIMMED REAL path table exported from `openapi.json@v2.5.1`
 * (fixture: `openapi-v2.5.1-paths.json`): every probe path must exist
 * verbatim as `GET` + `200 application/json` under the `/api` mount,
 * and the dead health routes must never be probed again.
 */
class OpenCodeHealthPathContractTest {

    private val fixture: JsonObject by lazy {
        val text = checkNotNull(
            javaClass.classLoader
                .getResourceAsStream("openapi-v2.5.1-paths.json")
                ?.bufferedReader()
                ?.readText(),
        ) { "fixture openapi-v2.5.1-paths.json missing from test resources" }
        Json.parseToJsonElement(text).jsonObject
    }

    /** `GET` routes in the real table that answer `200 application/json`. */
    private fun getJson200(path: String): Boolean {
        val item = fixture[path] as? JsonObject ?: return false
        val get = item["get"] as? JsonObject ?: return false
        val responses = get["responses"] as? JsonObject ?: return false
        val ok = responses["200"] as? JsonObject ?: return false
        // The trimmed fixture stores `content` as the openapi content
        // map's key list: ["application/json", ...].
        val content = ok["content"] as? JsonArray ?: return false
        return content.any { element ->
            (element as? JsonPrimitive)?.content?.contains("json") == true
        }
    }

    @Test
    fun `every health probe path exists verbatim under the api mount`() {
        assertTrue("probe list must not be empty", OpenCodeProtocol.healthProbePaths.isNotEmpty())
        for (path in OpenCodeProtocol.healthProbePaths) {
            val full = "/api$path"
            assertTrue("openapi@v2.5.1 must contain GET $full", fixture.containsKey(full))
            assertTrue("GET $full must answer 200 application/json", getJson200(full))
        }
        // The single best probe: documented server-info route.
        assertTrue(OpenCodeProtocol.healthProbePaths.first() == "/info")
    }

    @Test
    fun `the dead global health routes are never probed`() {
        for (dead in listOf("/global/health", "/health")) {
            assertFalse(
                "probe list must not contain the dead route $dead",
                OpenCodeProtocol.healthProbePaths.contains(dead),
            )
        }
        // The routes themselves do not exist in the pinned contract at all.
        assertFalse(fixture.containsKey("/global/health"))
        assertFalse(fixture.containsKey("/api/global/health"))
        assertFalse(fixture.containsKey("/health"))
        assertFalse(fixture.containsKey("/api/health"))
    }

    @Test
    fun `pick prefix rejects html spa answers and prefers the api mount`() {
        val html = HttpResult(200, "<html>spa</html>", "text/html")
        val json = HttpResult(200, "{}", "application/json")
        val missing = HttpResult(404, "not found", "text/plain")
        // The device failure shape: SPA 200 html + API 404 → no prefix.
        assertFalse(OpenCodeProtocol.pickPrefix(html, missing) != null)
        // Both JSON → `/api` wins the tie.
        assertTrue(OpenCodeProtocol.pickPrefix(json, json) == "/api")
        // Unprefixed-only JSON build → "".
        assertTrue(OpenCodeProtocol.pickPrefix(json, null) == "")
    }
}
