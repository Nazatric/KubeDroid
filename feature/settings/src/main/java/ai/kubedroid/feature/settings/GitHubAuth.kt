package ai.kubedroid.feature.settings

/**
 * Pure parsers for the GitHub device-code sign-in (tested without a
 * guest shell): `gh auth login --web` prints a one-time code we surface
 * copyable in the UI, and `gh auth status` is the verification source
 * of truth.
 */
object GitHubAuth {

    enum class Status { AUTHED, SIGNED_OUT, GH_MISSING, UNKNOWN }

    data class StatusReport(val status: Status, val account: String? = null)

    /** `First copy your one-time code: ABCD-1234` (gh's device-flow line). */
    fun parseDeviceCode(log: String): String? =
        Regex("""one-time code:\s*([A-Z0-9]{4}-[A-Z0-9]{4})""").find(log)
            ?.groupValues?.get(1)

    /** `gh auth status` → verified account, or why it is not signed in. */
    fun parseStatus(output: String, exitCode: Long): StatusReport {
        if (output.contains("gh: not found") || output.contains("command not found")) {
            return StatusReport(Status.GH_MISSING)
        }
        if (exitCode == 0L && output.contains("Logged in to github.com account")) {
            val account = Regex("""Logged in to github\.com account (\S+)""")
                .find(output)?.groupValues?.get(1)
            return StatusReport(Status.AUTHED, account)
        }
        if (exitCode != 0L || output.contains("You are not logged into")) {
            return StatusReport(Status.SIGNED_OUT)
        }
        return StatusReport(Status.UNKNOWN)
    }
}
