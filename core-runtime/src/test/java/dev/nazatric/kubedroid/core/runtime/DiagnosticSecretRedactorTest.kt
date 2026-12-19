package dev.nazatric.kubedroid.core.runtime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticSecretRedactorTest {
    @Test fun sessionCapIsFiveMegabytes() {
        assertTrue(DiagnosticLogManager.MAX_SESSION_BYTES == 5L * 1024 * 1024)
    }

    @Test fun redactsNamedCredentialsAndBearerValues() {
        val source = "api_key=abc123 Authorization: Bearer secret-token password: hunter2"
        val safe = DiagnosticSecretRedactor.redact(source)
        assertFalse(safe.contains("abc123"))
        assertFalse(safe.contains("secret-token"))
        assertFalse(safe.contains("hunter2"))
        assertTrue(safe.contains("[redacted]"))
    }

    @Test fun redactsGitHubVncUrlAndProviderSecrets() {
        val safe = DiagnosticSecretRedactor.redact(
            "ghp_abcdefghijklmnopqrstuvwxyz012345 VNC_PASS=one-time-pass https://user:private-password@example.test sk-proj-abcdefghijklmnopqrstuvwxyz012345",
        )
        assertFalse(safe.contains("ghp_"))
        assertFalse(safe.contains("one-time-pass"))
        assertFalse(safe.contains("private-password"))
        assertFalse(safe.contains("sk-proj-"))
    }
}
