package dev.nazatric.kubedroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubApiTest {
    @Test fun createsPullRequestThroughInjectedExecutorWithoutNetwork() {
        var method = ""
        var url = ""
        var auth = ""
        var body = ""
        val api = GitHubApi(requestExecutor = { requestMethod, requestUrl, token, requestBody ->
            method = requestMethod
            url = requestUrl
            auth = token
            body = requestBody.orEmpty()
            GitHubApiResponse(42, "https://github.com/acme/app/pull/42", "Add changes")
        })
        val result = api.createPullRequest("secret-token", "acme", "app", "Add changes", "Details", "feature/work", "main")
        assertEquals(42, result.number)
        assertEquals("POST", method)
        assertEquals("https://api.github.com/repos/acme/app/pulls", url)
        assertEquals("secret-token", auth)
        assertTrue(body.contains("\"head\":\"feature/work\""))
        assertFalse(body.contains("secret-token"))
    }

    @Test fun rejectsMalformedRepoBranchAndMissingCredentialBeforeRequest() {
        var called = false
        val api = GitHubApi(requestExecutor = { _, _, _, _ -> called = true; GitHubApiResponse(1, "url", "title") })
        assertFalse(runCatching { api.createPullRequest("token", "../bad", "repo", "Title", "", "feature") }.isSuccess)
        assertFalse(runCatching { api.createPullRequest("token", "owner", "repo", "Title", "", "../main") }.isSuccess)
        assertFalse(runCatching { api.createPullRequest("", "owner", "repo", "Title", "", "feature") }.isSuccess)
        assertFalse(called)
    }
}
