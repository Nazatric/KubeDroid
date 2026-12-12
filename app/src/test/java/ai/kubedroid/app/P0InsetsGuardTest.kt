package ai.kubedroid.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-1 device-report guards: edge-to-edge must be armed with TRANSPARENT
 * dark bars, and the ROOT layout must pad the status bar exactly ONCE
 * (statusBarsPadding first, then consume) so every top bar, back button
 * and the crash banner renders below the system clock without doubling.
 */
class P0InsetsGuardTest {

    private fun source(vararg candidates: String): String {
        val file = candidates.map { File(it) }.firstOrNull { it.exists() }
            ?: error("source file not found: ${candidates.joinToString()}")
        return file.readText()
    }

    @Test
    fun `main activity arms edge to edge with transparent dark bars`() {
        val main = source(
            "src/main/java/ai/kubedroid/app/MainActivity.kt",
            "app/src/main/java/ai/kubedroid/app/MainActivity.kt",
        )
        assertTrue(
            "enableEdgeToEdge must use SystemBarStyle.dark(TRANSPARENT)",
            main.contains("SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)"),
        )
    }

    @Test
    fun `app root pads status bar once then consumes for children`() {
        val root = source(
            "src/main/java/ai/kubedroid/app/AppRoot.kt",
            "app/src/main/java/ai/kubedroid/app/AppRoot.kt",
        )
        val column = root.substringAfter("Column(").substringBefore("crashBanner?.let")
        val pad = column.indexOf(".statusBarsPadding()")
        val consume = column.indexOf(".consumeWindowInsets(WindowInsets.statusBars)")
        assertTrue("root Column must pad the status bar", pad >= 0)
        assertTrue(
            "root Column must consume the status bar for descendants",
            consume >= 0,
        )
        assertTrue(
            "pad must come BEFORE consume (consume-without-pad = under the clock)",
            pad < consume,
        )
        assertTrue(
            "root Column must paint an opaque background (edge-to-edge window)",
            column.contains(".background("),
        )
    }
}
