package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxLaunchSpecBuilderTest {
    @Test fun prootUsesFakeRootSafeBindingsAndCleanLoginEnvironment() {
        val base = Files.createTempDirectory("launch").toFile()
        try {
            val lib = File(base, "lib").apply { mkdirs() }
            val root = File(base, "root").apply { mkdirs() }
            val workspace = File(base, "workspace").apply { mkdirs() }
            val tmp = File(base, "tmp")
            val spec = LinuxLaunchSpecBuilder.build(LinuxDistro.UBUNTU, LinuxEngineType.PROOT, lib, root, workspace, tmp)
            assertEquals(File(lib, "libproot.so").absolutePath, spec.executable)
            assertTrue(spec.args.containsAll(listOf("-0", "--link2symlink", "-r", root.absolutePath, "-b", "${workspace.absolutePath}:/workspace", "-w", "/workspace")))
            assertTrue(spec.args.contains("PS1=~/workspace $ "))
            assertTrue(spec.args.containsAll(listOf("/bin/bash", "--login")))
            assertEquals(File(lib, "libproot_loader.so").absolutePath, spec.environment["PROOT_LOADER"])
            assertEquals(tmp.absolutePath, spec.environment["PROOT_TMP_DIR"])
            assertEquals("1", spec.environment["PROOT_NO_SECCOMP"])
            assertEquals(lib.absolutePath, spec.environment["LD_LIBRARY_PATH"])
            assertEquals(":1", spec.environment["DISPLAY"])
            assertTrue(spec.args.contains("DISPLAY=:1"))
        } finally { base.deleteRecursively() }
    }

    @Test fun commandLaunchKeepsCredentialsOutOfGitConfigurationArguments() {
        val base = Files.createTempDirectory("launch-command").toFile()
        try {
            val workspace = File(base, "project").apply { mkdirs() }
            val spec = LinuxLaunchSpecBuilder.build(
                LinuxDistro.UBUNTU, LinuxEngineType.PROOT, File(base, "lib"), File(base, "root"), workspace, File(base, "tmp"),
                command = listOf("/bin/sh", "-lc", "git status --short"),
                commandEnvironment = mapOf("GIT_ASKPASS" to "/workspace/askpass"),
            )
            assertTrue(spec.args.contains("GIT_ASKPASS=/workspace/askpass"))
            assertTrue(spec.args.contains("/bin/sh"))
            assertTrue(spec.args.contains("git status --short"))
            assertTrue(!spec.args.any { it.startsWith("https://") })
        } finally { base.deleteRecursively() }
    }

    @Test fun providerEnvironmentIsInjectedForLinuxAndFallbackShells() {
        val base = Files.createTempDirectory("provider-env").toFile()
        try {
            val workspace = File(base, "workspace").apply { mkdirs() }
            val environment = mapOf("OPENAI_API_KEY" to "private-test-key")
            val linux = LinuxLaunchSpecBuilder.build(LinuxDistro.UBUNTU, LinuxEngineType.PROOT, File(base, "lib"), File(base, "root"), workspace, File(base, "tmp"), commandEnvironment = environment)
            val fallback = LinuxLaunchSpecBuilder.build(null, LinuxEngineType.FALLBACK_SHELL, File(base, "lib"), File(base, "root"), workspace, File(base, "tmp"), commandEnvironment = environment)
            assertTrue(linux.args.contains("OPENAI_API_KEY=private-test-key"))
            assertEquals("private-test-key", fallback.environment["OPENAI_API_KEY"])
            assertTrue(workspace.listFiles().orEmpty().none { it.readText().contains("private-test-key") })
        } finally { base.deleteRecursively() }
    }

    @Test fun shrootUsesItsPackagedLauncherAndWorkspaceBinding() {
        val base = Files.createTempDirectory("shroot")
        try {
            val spec = LinuxLaunchSpecBuilder.build(
                LinuxDistro.ALPINE,
                LinuxEngineType.SHROOT,
                base.resolve("lib").toFile(),
                base.resolve("root").toFile(),
                base.resolve("workspace").toFile(),
                base.resolve("tmp").toFile(),
            )
            assertEquals(base.resolve("lib/libshroot_cli.so").toFile().absolutePath, spec.executable)
            assertTrue(spec.args.contains("--bind"))
            assertTrue(spec.args.containsAll(listOf("--bind", base.resolve("workspace").toString(), "/workspace")))
            assertTrue(spec.args.contains("PS1=~/workspace $ "))
            assertTrue(spec.args.containsAll(listOf("--runtime", base.resolve("lib").toString())))
            assertEquals(null, spec.environment["PROOT_LOADER"])
            assertEquals(base.resolve("lib").toString(), spec.environment["LD_LIBRARY_PATH"])
        } finally { base.toFile().deleteRecursively() }
    }

    @Test fun alpineAndFallbackSpecsUseTheirExpectedShells() {
        val base = Files.createTempDirectory("launch-fallback").toFile()
        try {
            val workspace = File(base, "workspace").apply { mkdirs() }
            val spec = LinuxLaunchSpecBuilder.build(LinuxDistro.ALPINE, LinuxEngineType.PROOT, File(base, "lib"), File(base, "root"), workspace, File(base, "tmp"))
            assertTrue(spec.args.containsAll(listOf("/bin/sh", "-l")))
            val fallback = LinuxLaunchSpecBuilder.build(null, LinuxEngineType.FALLBACK_SHELL, File(base, "lib"), File(base, "root"), workspace, File(base, "tmp"))
            assertEquals("/system/bin/sh", fallback.executable)
            assertEquals("$ ", fallback.environment["PS1"])
            assertTrue(fallback.environment.containsKey("ENV"))
        } finally { base.deleteRecursively() }
    }
}
