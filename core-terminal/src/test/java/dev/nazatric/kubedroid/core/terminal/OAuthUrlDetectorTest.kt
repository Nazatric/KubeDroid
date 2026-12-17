package dev.nazatric.kubedroid.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OAuthUrlDetectorTest {
    @Test fun detectsPhoneBrowserDeviceAndAuthorizationLinks() {
        assertEquals("https://github.com/login/device", OAuthUrlDetector.detect("Open https://github.com/login/device and enter your code"))
        assertEquals("https://accounts.google.com/o/oauth2/authorize", OAuthUrlDetector.detect("\u001B[32mhttps://accounts.google.com/o/oauth2/authorize\u001B[0m"))
    }

    @Test fun ignoresNonHttpsAndUnrelatedLinks() {
        assertNull(OAuthUrlDetector.detect("https://example.com/login"))
        assertNull(OAuthUrlDetector.detect("http://github.com/login/device"))
    }
}
