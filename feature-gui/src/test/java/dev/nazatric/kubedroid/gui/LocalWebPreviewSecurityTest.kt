package dev.nazatric.kubedroid.gui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalWebPreviewSecurityTest {
    @Test fun normalizesPortShorthandAndAcceptsLoopbackHosts() {
        assertEquals("http://127.0.0.1:3000", LocalWebPreviewSecurity.normalizeUrl("3000"))
        assertEquals("http://127.0.0.1:5173", LocalWebPreviewSecurity.normalizeUrl(":5173"))
        assertEquals("http://127.0.0.1:3000/app", LocalWebPreviewSecurity.normalizeUrl("http://127.0.0.1:3000/app"))
        assertEquals("http://localhost:5173/", LocalWebPreviewSecurity.normalizeUrl("http://localhost:5173/"))
        assertEquals("http://[::1]:8000", LocalWebPreviewSecurity.normalizeUrl("http://[::1]:8000"))
    }

    @Test fun rejectsExternalSchemesAndInvalidPorts() {
        listOf(
            "https://example.com", "http://example.com:3000", "file:///etc/passwd", "javascript:alert(1)",
            "content://workspace/file", "http://localhost", "http://localhost:0", "http://localhost:65536",
            "http://user@localhost:3000", "http://localhost:abc", "data:text/plain,hello",
        ).forEach { assertNull("Rejected $it", LocalWebPreviewSecurity.normalizeUrl(it)) }
        assertFalse(LocalWebPreviewSecurity.isAllowedUrl("http://192.168.1.4:3000"))
    }
}
