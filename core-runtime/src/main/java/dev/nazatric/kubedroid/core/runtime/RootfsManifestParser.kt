package dev.nazatric.kubedroid.core.runtime

/** Parsers for the official Ubuntu SHA256SUMS and Alpine latest-releases.yaml formats. */
object RootfsManifestParser {
    fun parseUbuntu(text: String): RootfsRelease = LinuxDistroCatalog.resolveUbuntu(text)
    fun parseAlpine(text: String): RootfsRelease = LinuxDistroCatalog.resolveAlpine(text)
}
