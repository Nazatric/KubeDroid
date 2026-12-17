package dev.nazatric.kubedroid.core.runtime

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class LinuxEngineDetectorTest {
    @Test fun parsesAndroidKernelReleases() {
        assertEquals(6 to 1, LinuxEngineDetector.parseKernelVersion("6.1.75-android14-11-g123"))
        assertEquals(5 to 15, LinuxEngineDetector.parseKernelVersion("5.15.0"))
        assertEquals(4 to 19, LinuxEngineDetector.parseKernelVersion("4.19.157-perf"))
        assertEquals(null, LinuxEngineDetector.parseKernelVersion("kernel-6.1"))
        assertEquals(null, LinuxEngineDetector.parseKernelVersion(""))
    }

    @Test fun prefersShrootOnlyOnSupportedKernelAndOtherwiseUsesProot() {
        val directory = Files.createTempDirectory("engines").toFile()
        try {
            val shroot = File(directory, "libshroot_cli.so").apply { writeText("engine"); setExecutable(true) }
            File(directory, "libshroot.so").writeText("shared library")
            listOf("image", "run", "supervisor", "bootstrap", "service").forEach { helper ->
                File(directory, "libshroot_guest_$helper.so").apply { writeText("helper"); setExecutable(true) }
            }
            val proot = File(directory, "libproot.so").apply { writeText("engine"); setExecutable(true) }
            val loader = File(directory, "libproot_loader.so").apply { writeText("loader"); setExecutable(true) }
            assertEquals(LinuxEngineType.SHROOT, LinuxEngineDetector.detect("6.1.75-android14-11", directory))
            assertEquals(LinuxEngineType.SHROOT, LinuxEngineDetector.detect("5.15.0", directory))
            assertEquals(LinuxEngineType.PROOT, LinuxEngineDetector.detect("4.19.157-perf", directory))
            File(directory, "libshroot_guest_image.so").delete()
            assertEquals(LinuxEngineType.PROOT, LinuxEngineDetector.detect("6.1.75", directory))
            shroot.setExecutable(false)
            assertEquals(LinuxEngineType.PROOT, LinuxEngineDetector.detect("6.1.75", directory))
            loader.delete()
            assertEquals(LinuxEngineType.FALLBACK_SHELL, LinuxEngineDetector.detect("6.1.75", directory))
            proot.delete()
            assertEquals(LinuxEngineType.FALLBACK_SHELL, LinuxEngineDetector.detect("6.1.75", directory))
        } finally { directory.deleteRecursively() }
    }
}
