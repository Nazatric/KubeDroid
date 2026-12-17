package dev.nazatric.kubedroid.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class RootfsManifestParserTest {
    @Test fun parsesUbuntuPointReleaseAndExactChecksumRow() {
        val checksum = "a".repeat(64)
        val release = RootfsManifestParser.parseUbuntu("""
            ${"b".repeat(64)} *ubuntu-base-24.04-base-arm64.tar.gz
            $checksum *ubuntu-base-24.04.2-base-arm64.tar.gz
            ${"c".repeat(64)} *ubuntu-base-24.04.1-base-amd64.tar.gz
        """.trimIndent())
        assertEquals("ubuntu-base-24.04.2-base-arm64.tar.gz", release.fileName)
        assertEquals(checksum, release.sha256)
        assertEquals("https", release.downloadUrl.protocol)
    }

    @Test fun parsesCurrentAlpineArm64MiniRootfsEntry() {
        val checksum = "d".repeat(64)
        val release = RootfsManifestParser.parseAlpine("""
            - file: alpine-minirootfs-3.22.1-aarch64.tar.gz
              size: 3980000
              sha256: $checksum
              branch: v3.22
              repo: main
              arch: aarch64
            - file: alpine-minirootfs-3.22.1-x86_64.tar.gz
              sha256: ${"e".repeat(64)}
              arch: x86_64
        """.trimIndent())
        assertEquals("alpine-minirootfs-3.22.1-aarch64.tar.gz", release.fileName)
        assertEquals(checksum, release.sha256)
    }
}
