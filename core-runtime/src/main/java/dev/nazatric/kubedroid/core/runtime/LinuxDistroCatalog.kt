package dev.nazatric.kubedroid.core.runtime

import java.net.URL

enum class LinuxDistro(
    val title: String,
    val badge: String,
    val subtitle: String,
    val loginShell: List<String>,
) {
    UBUNTU("Ubuntu", "Recommended", "Best for Node, Python, and AI tools", listOf("/bin/bash", "--login")),
    ALPINE("Alpine", "Fast & tiny", "Downloads in seconds", listOf("/bin/sh", "-l")),
}

data class RootfsRelease(val fileName: String, val sha256: String, val downloadUrl: URL)

object LinuxDistroCatalog {
    const val UBUNTU_RELEASES = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/"
    const val ALPINE_LATEST = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/aarch64/latest-releases.yaml"
    const val ALPINE_RELEASES = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/aarch64/"

    fun resolveUbuntu(sha256Sums: String): RootfsRelease {
        val rows = sha256Sums.lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64})\\s+[* ]?(ubuntu-base-24\\.04(?:\\.[0-9]+)?-base-arm64\\.tar\\.gz)$").find(line.trim())
            match?.let { it.groupValues[1].lowercase() to it.groupValues[2] }
        }.toList()
        val row = rows.maxWithOrNull { first, second ->
            compareVersions(
                first.second.removePrefix("ubuntu-base-").removeSuffix("-base-arm64.tar.gz"),
                second.second.removePrefix("ubuntu-base-").removeSuffix("-base-arm64.tar.gz"),
            )
        }
            ?: error("Ubuntu download details are unavailable")
        return RootfsRelease(row.second, row.first, URL(UBUNTU_RELEASES + row.second))
    }

    fun resolveAlpine(latestReleasesYaml: String): RootfsRelease {
        val blocks = latestReleasesYaml.split(Regex("(?m)^\\s*-\\s*file:")).drop(1)
        val releases = blocks.mapNotNull { block ->
            val fileName = block.lineSequence().firstOrNull()?.trim()?.trim('"', '\'') ?: return@mapNotNull null
            if (!fileName.matches(Regex("alpine-minirootfs-[0-9.]+-aarch64\\.tar\\.gz"))) return@mapNotNull null
            val hash = Regex("(?m)^\\s*sha256:\\s*['\"]?([a-fA-F0-9]{64})['\"]?\\s*$")
                .find(block)?.groupValues?.get(1)?.lowercase() ?: return@mapNotNull null
            fileName to hash
        }
        val release = releases.maxWithOrNull { first, second ->
            compareVersions(
                first.first.removePrefix("alpine-minirootfs-").removeSuffix("-aarch64.tar.gz"),
                second.first.removePrefix("alpine-minirootfs-").removeSuffix("-aarch64.tar.gz"),
            )
        }
            ?: error("Alpine download details are unavailable")
        return RootfsRelease(release.first, release.second, URL(ALPINE_RELEASES + release.first))
    }

    private fun compareVersions(left: String, right: String): Int {
        val a = Regex("\\d+").findAll(left).map { it.value.toInt() }.toList()
        val b = Regex("\\d+").findAll(right).map { it.value.toInt() }.toList()
        for (index in 0 until maxOf(a.size, b.size)) {
            val comparison = (a.getOrElse(index) { 0 }).compareTo(b.getOrElse(index) { 0 })
            if (comparison != 0) return comparison
        }
        return left.compareTo(right)
    }
}
