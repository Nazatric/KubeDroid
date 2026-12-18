package dev.nazatric.kubedroid

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GitHubApiResponse(val number: Int, val url: String, val title: String)

fun interface GitHubRequestExecutor {
    fun execute(method: String, url: String, token: String, body: String?): GitHubApiResponse
}

class GitHubApi(
    private val clientId: String = BuildConfig.GITHUB_OAUTH_CLIENT_ID,
    private val requestExecutor: GitHubRequestExecutor? = null,
) {
    data class DeviceCode(val deviceCode: String, val userCode: String, val verificationUri: String, val intervalSeconds: Long, val expiresInSeconds: Long)
    sealed interface DevicePoll {
        data class Authorized(val token: String) : DevicePoll
        data object Pending : DevicePoll
        data object SlowDown : DevicePoll
        data object Expired : DevicePoll
        data object Denied : DevicePoll
    }

    fun startDeviceFlow(): DeviceCode {
        require(clientId.isNotBlank()) { "Device sign-in is not configured" }
        val data = postForm("https://github.com/login/device/code", mapOf("client_id" to clientId, "scope" to "repo"))
        return DeviceCode(
            deviceCode = data.getString("device_code"),
            userCode = data.getString("user_code"),
            verificationUri = data.getString("verification_uri"),
            intervalSeconds = data.optLong("interval", 5),
            expiresInSeconds = data.optLong("expires_in", 900),
        )
    }

    fun pollDeviceFlow(deviceCode: String): DevicePoll {
        val data = postForm(
            "https://github.com/login/oauth/access_token",
            mapOf("client_id" to clientId, "device_code" to deviceCode, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"),
        )
        return when (data.optString("error")) {
            "authorization_pending" -> DevicePoll.Pending
            "slow_down" -> DevicePoll.SlowDown
            "expired_token" -> DevicePoll.Expired
            "access_denied" -> DevicePoll.Denied
            else -> data.optString("access_token").takeIf(String::isNotBlank)?.let(DevicePoll::Authorized) ?: DevicePoll.Denied
        }
    }

    fun createPullRequest(token: String, owner: String, repository: String, title: String, body: String, head: String, base: String = "main"): GitHubApiResponse {
        require(token.isNotBlank()) { "Connect to GitHub first" }
        require(owner.matches(Regex("[A-Za-z0-9-]{1,39}")) && repository.matches(Regex("[A-Za-z0-9._-]{1,100}"))) { "Check the repository name" }
        require(title.isNotBlank() && title.length <= 256 && body.length <= 65_536) { "Check the pull request details" }
        require(validBranch(head) && validBranch(base)) { "Check the branch names" }
        val endpoint = "https://api.github.com/repos/$owner/$repository/pulls"
        val payload = "{\"title\":${quoteJson(title)},\"body\":${quoteJson(body)},\"head\":${quoteJson(head)},\"base\":${quoteJson(base)}}"
        return requestExecutor?.execute("POST", endpoint, token, payload) ?: requestJson("POST", endpoint, token, payload).let {
            GitHubApiResponse(it.getInt("number"), it.getString("html_url"), it.optString("title", title))
        }
    }

    fun validateToken(token: String): String {
        require(token.isNotBlank()) { "Enter a GitHub token" }
        val connection = URL("https://api.github.com/user").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (connection.responseCode !in 200..299) throw IllegalStateException("GitHub could not verify this token")
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getString("login")
        } finally { connection.disconnect() }
    }

    private fun requestJson(method: String, url: String, token: String, body: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val result = JSONObject(stream?.bufferedReader()?.use { it.readText() }.orEmpty())
            if (connection.responseCode !in 200..299) throw IllegalStateException(result.optString("message", "GitHub could not create the pull request"))
            return result
        } finally { connection.disconnect() }
    }

    private fun quoteJson(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '"' -> append("\"")
                '\' -> append("\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }

    private fun validBranch(value: String) = value.isNotBlank() && value.length <= 255 &&
        value.matches(Regex("[A-Za-z0-9][A-Za-z0-9._/-]*")) && !value.contains("..") &&
        !value.contains("//") && !value.endsWith("/") && !value.endsWith(".lock")

    private fun postForm(url: String, fields: Map<String, String>): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val body = fields.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return JSONObject(text)
        } finally { connection.disconnect() }
    }

    private fun encode(value: String): String = java.net.URLEncoder.encode(value, Charsets.UTF_8.name())
}
