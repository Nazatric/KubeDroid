package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.util.EnumSet
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream

/** Extracts tar.gz entries without allowing archive paths or links to escape the staging root. */
object SafeTarExtractor {
    data class Result(val filesExtracted: Int, val rejectedEntries: Int)
    private data class DeferredLink(val path: Path, val linkName: String, val hard: Boolean, val mode: Int)

    fun extract(archive: File, targetDirectory: File, onEntry: (Int) -> Unit = {}): Result {
        require(targetDirectory.exists() || targetDirectory.mkdirs()) { "Could not create install folder" }
        val root = targetDirectory.toPath().toAbsolutePath().normalize()
        val links = mutableListOf<DeferredLink>()
        val directories = mutableListOf<Pair<Path, Int>>()
        var extracted = 0
        var rejected = 0
        GzipCompressorInputStream(archive.inputStream().buffered()).use { gzip ->
            TarArchiveInputStream(gzip).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    val destination = safePath(root, entry.name)
                    if (destination == null) {
                        rejected++
                        continue
                    }
                    when {
                        entry.isSymbolicLink -> links += DeferredLink(destination, entry.linkName, false, entry.mode)
                        entry.isLink -> links += DeferredLink(destination, entry.linkName, true, entry.mode)
                        entry.isDirectory -> {
                            if (!safeParents(root, destination.parent)) {
                                rejected++
                                continue
                            }
                            Files.createDirectories(destination)
                            directories += destination to entry.mode
                        }
                        entry.isFile -> {
                            if (!safeParents(root, destination.parent)) {
                                rejected++
                                continue
                            }
                            Files.createDirectories(destination.parent)
                            Files.newOutputStream(destination).use { output -> tar.copyTo(output) }
                            applyMode(destination, entry.mode)
                            extracted++
                        }
                    }
                    onEntry(extracted)
                }
            }
        }
        links.filter { it.hard }.forEach { link ->
            val target = safePath(root, link.linkName)
            if (target == null || !Files.exists(target) || !safeParents(root, link.path.parent)) {
                rejected++
            } else {
                Files.createDirectories(link.path.parent)
                Files.copy(target, link.path, StandardCopyOption.REPLACE_EXISTING)
                applyMode(link.path, link.mode)
                extracted++
            }
        }
        links.filterNot { it.hard }.forEach { link ->
            if (!safeParents(root, link.path.parent)) {
                rejected++
            } else {
                val raw = Path.of(link.linkName)
                val target = if (raw.isAbsolute) root.resolve(raw.toString().trimStart('/')).normalize()
                else link.path.parent.resolve(raw).normalize()
                if (!target.startsWith(root)) {
                    rejected++
                } else {
                    Files.createDirectories(link.path.parent)
                    runCatching {
                        Files.deleteIfExists(link.path)
                        Files.createSymbolicLink(link.path, link.path.parent.relativize(target))
                        extracted++
                    }.onFailure { rejected++ }
                }
            }
        }
        directories.asReversed().forEach { (directory, mode) -> applyMode(directory, mode) }
        return Result(extracted, rejected)
    }

    private fun safePath(root: Path, name: String): Path? {
        if (name.isBlank() || name.startsWith('/')) return null
        val path = root.resolve(name).normalize()
        return path.takeIf { it.startsWith(root) }
    }

    private fun safeParents(root: Path, parent: Path?): Boolean {
        var current = parent ?: return true
        while (current != root && current.startsWith(root)) {
            if (Files.isSymbolicLink(current)) return false
            current = current.parent ?: return false
        }
        return current == root
    }

    private fun applyMode(path: Path, mode: Int) {
        val permissions = EnumSet.noneOf(PosixFilePermission::class.java)
        if (mode and 0b100_000_000 != 0) permissions += PosixFilePermission.OWNER_READ
        if (mode and 0b010_000_000 != 0) permissions += PosixFilePermission.OWNER_WRITE
        if (mode and 0b001_000_000 != 0) permissions += PosixFilePermission.OWNER_EXECUTE
        if (mode and 0b000_100_000 != 0) permissions += PosixFilePermission.GROUP_READ
        if (mode and 0b000_010_000 != 0) permissions += PosixFilePermission.GROUP_WRITE
        if (mode and 0b000_001_000 != 0) permissions += PosixFilePermission.GROUP_EXECUTE
        if (mode and 0b000_000_100 != 0) permissions += PosixFilePermission.OTHERS_READ
        if (mode and 0b000_000_010 != 0) permissions += PosixFilePermission.OTHERS_WRITE
        if (mode and 0b000_000_001 != 0) permissions += PosixFilePermission.OTHERS_EXECUTE
        runCatching { Files.setPosixFilePermissions(path, permissions) }
        if (mode and 0b001_001_001 != 0) path.toFile().setExecutable(true, false)
    }
}
