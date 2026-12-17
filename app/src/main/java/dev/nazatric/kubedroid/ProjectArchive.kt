package dev.nazatric.kubedroid

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun exportProjectAsZip(projectDirectory: File, destination: File) {
    val root = projectDirectory.canonicalFile
    require(root.isDirectory) { "Project folder is missing" }
    ZipOutputStream(FileOutputStream(destination).buffered()).use { zip ->
        root.walkTopDown().filter { it.isFile && it.name != ".git" && ".git" !in it.relativeTo(root).invariantSeparatorsPath.split('/') }
            .filter { it.canonicalFile.toPath().startsWith(root.toPath()) }
            .forEach { file ->
                val path = file.relativeTo(root).invariantSeparatorsPath
                zip.putNextEntry(ZipEntry("${root.name}/$path"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
    }
}
