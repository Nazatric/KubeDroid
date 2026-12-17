package dev.nazatric.kubedroid.core.terminal

import java.io.File

data class PtyLaunchSpec(
    val executable: String,
    val args: List<String>,
    val workingDir: String,
    val environment: Map<String, String>,
) {
    fun argumentVector(): Array<String> = arrayOf(executable, *args.toTypedArray())

    fun environmentVector(): Array<String> = environment.entries
        .sortedBy { it.key }
        .map { (key, value) -> "$key=$value" }
        .toTypedArray()

    companion object {
        fun localWorkspace(
            filesDir: File,
            environmentOverrides: Map<String, String> = emptyMap(),
            workingDirectory: File = File(filesDir, "workspace"),
        ): PtyLaunchSpec {
            val workspace = workingDirectory.apply {
                if (!exists() && !mkdirs()) error("Could not create workspace")
                require(isDirectory) { "Workspace path is not a directory" }
            }.absoluteFile
            val shellRc = File(filesDir, ".kubedroid-shrc").apply {
                writeText("PS1='\$ '\nexport PS1\n")
            }
            val environment = linkedMapOf(
                "TERM" to "xterm-256color",
                "COLORTERM" to "truecolor",
                "HOME" to workspace.path,
                "PWD" to workspace.path,
                "LANG" to "en_US.UTF-8",
                "PATH" to "/system/bin:/system/xbin",
                "PS1" to "\$ ",
                "ENV" to shellRc.absolutePath,
            )
            environment.putAll(environmentOverrides)
            return PtyLaunchSpec(
                executable = "/system/bin/sh",
                args = listOf("-i"),
                workingDir = workspace.path,
                environment = environment,
            )
        }
    }
}
