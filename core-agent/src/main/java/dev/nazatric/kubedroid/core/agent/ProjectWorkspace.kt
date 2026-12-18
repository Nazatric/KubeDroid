package dev.nazatric.kubedroid.core.agent

import java.io.File
import java.io.IOException

/** Private project storage rooted below filesDir/workspace/projects. */
class ProjectWorkspace(filesDirectory: File) {
    val root: File = File(File(filesDirectory, "workspace"), "projects").apply {
        if (!exists() && !mkdirs()) throw IOException("Could not create projects folder")
        if (!isDirectory) throw IOException("Projects path is not a folder")
    }.canonicalFile

    fun projects(): List<ProjectEntry> = root.listFiles().orEmpty()
        .filter { it.isDirectory && it.canonicalFile.parentFile == root }
        .sortedBy { it.name.lowercase() }
        .map { ProjectEntry(it.name, it, File(it, ".git").exists()) }

    fun create(name: String): ProjectEntry {
        val safeName = validateName(name)
        val target = child(safeName)
        if (!target.mkdir()) throw IOException("A project with that name already exists")
        return ProjectEntry(safeName, target, false)
    }

    fun project(name: String): ProjectEntry? {
        val target = child(validateName(name))
        return target.takeIf { it.isDirectory }?.let { ProjectEntry(it.name, it, File(it, ".git").exists()) }
    }

    fun resolveFile(projectName: String, relativePath: String): File {
        val project = project(projectName) ?: throw IOException("Project not found")
        require(relativePath.isNotBlank()) { "Choose a file" }
        val file = File(project.directory, relativePath).canonicalFile
        require(file.toPath().startsWith(project.directory.canonicalFile.toPath())) { "File is outside this project" }
        return file
    }

    fun files(projectName: String): List<ProjectFile> {
        val project = project(projectName) ?: throw IOException("Project not found")
        return project.directory.walkTopDown()
            .onEnter { dir ->
                dir.canonicalFile.toPath().startsWith(project.directory.canonicalFile.toPath()) &&
                    (dir == project.directory || dir.name !in setOf(".git", ".kubedroid"))
            }
            .filter { it.isFile && it.name != ".git" && it.canonicalFile.toPath().startsWith(project.directory.canonicalFile.toPath()) }
            .map { ProjectFile(it.relativeTo(project.directory).invariantSeparatorsPath, it.length()) }
            .sortedBy { it.path.lowercase() }
            .toList()
    }

    fun read(projectName: String, relativePath: String): String {
        val file = resolveFile(projectName, relativePath)
        require(file.isFile && file.length() <= MAX_EDIT_BYTES) { "File is missing or too large to edit" }
        return file.readText(Charsets.UTF_8)
    }

    /** Reads the root-level project guidance without following a path outside the project. */
    fun readAgentInstructions(projectName: String): String? {
        val project = project(projectName) ?: throw IOException("Project not found")
        val file = File(project.directory, "AGENTS.md").canonicalFile
        require(file.toPath().startsWith(project.directory.canonicalFile.toPath())) { "Project instructions are outside this project" }
        if (!file.exists()) return null
        require(file.isFile && file.length() <= MAX_AGENT_INSTRUCTIONS_BYTES) { "AGENTS.md is too large to load" }
        return file.readText(Charsets.UTF_8)
    }

    fun write(projectName: String, relativePath: String, contents: String) {
        require(contents.toByteArray(Charsets.UTF_8).size <= MAX_EDIT_BYTES) { "File is too large to edit" }
        val file = resolveFile(projectName, relativePath)
        val projectRoot = project(projectName)?.directory?.canonicalFile ?: throw IOException("Project not found")
        require(!file.toPath().startsWith(File(projectRoot, ".git").canonicalFile.toPath())) { "Git metadata cannot be edited" }
        require(file.parentFile?.exists() == true || file.parentFile?.mkdirs() == true) { "Could not create file folder" }
        file.writeText(contents, Charsets.UTF_8)
    }

    fun delete(projectName: String): Boolean {
        val target = project(projectName)?.directory ?: return false
        return target.deleteRecursively()
    }

    private fun child(name: String): File {
        val file = File(root, name).canonicalFile
        require(file.parentFile == root) { "Invalid project name" }
        return file
    }

    private fun validateName(name: String): String {
        val normalized = name.trim()
        require(normalized.matches(Regex("[A-Za-z0-9][A-Za-z0-9._ -]{0,63}")) && normalized != "." && normalized != "..") {
            "Use a simple project name"
        }
        return normalized
    }

    companion object {
        const val MAX_EDIT_BYTES = 2 * 1024 * 1024
        const val MAX_AGENT_INSTRUCTIONS_BYTES = 64 * 1024
    }
}

data class ProjectEntry(val name: String, val directory: File, val isGitRepository: Boolean)
data class ProjectFile(val path: String, val sizeBytes: Long)

/** Lightweight language hint for editor presentation; intentionally not a parser. */
object SourceLanguage {
    fun fromPath(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "kt", "kts" -> "Kotlin"
        "java" -> "Java"
        "js", "jsx", "mjs" -> "JavaScript"
        "ts", "tsx" -> "TypeScript"
        "py" -> "Python"
        "sh", "bash" -> "Shell"
        "json" -> "JSON"
        "xml" -> "XML"
        "html", "htm" -> "HTML"
        "css" -> "CSS"
        "md" -> "Markdown"
        "yml", "yaml" -> "YAML"
        else -> "Plain text"
    }
}
