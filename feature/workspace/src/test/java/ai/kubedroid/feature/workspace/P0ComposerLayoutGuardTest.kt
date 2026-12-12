package ai.kubedroid.feature.workspace

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-2 device-report guards: the composer card must WRAP its content
 * height (never fill the screen), the accent stripe must be drawn (never
 * measured — a fillMaxHeight child inflated the card to full height and
 * starved the feed), the Model pill lives only in the top bar, the slash
 * control is a real `/` chip (never the `>_` terminal icon), and the feed
 * is a full-bleed #000000 stage with no side border lines.
 *
 * Source-level assertions on purpose: these regressions are pure layout
 * mistakes that unit tests of pure functions cannot see.
 */
class P0ComposerLayoutGuardTest {

    private fun source(vararg candidates: String): String {
        val file = candidates.map { File(it) }.firstOrNull { it.exists() }
            ?: error("source file not found: ${candidates.joinToString()}")
        return file.readText()
    }

    private val composer: String by lazy {
        source(
            "src/main/java/ai/kubedroid/feature/workspace/Composer.kt",
            "feature/workspace/src/main/java/ai/kubedroid/feature/workspace/Composer.kt",
        )
    }

    private val composerBody: String by lazy {
        composer.substringAfter("fun Composer(")
            .substringBefore("internal fun shortModelName")
    }

    @Test
    fun `composer root wraps height - never fillMaxSize fillMaxHeight or weight`() {
        assertFalse(
            "composer root must not use fillMaxSize()",
            composerBody.contains("fillMaxSize("),
        )
        assertFalse(
            "the card must not use fillMaxHeight() — that is the giant-composer bug",
            composerBody.contains("fillMaxHeight("),
        )
        assertTrue(
            "root Surface must fill width and wrap content height",
            composerBody.contains(".fillMaxWidth()"),
        )
    }

    @Test
    fun `accent stripe is drawn not measured and card has no border stroke`() {
        assertTrue(
            "stripe must be drawn via drawBehind (no measured Box child)",
            composerBody.contains("drawBehind"),
        )
        assertFalse(
            "no measured stripe Box — a full-height child inflates the card",
            composerBody.contains(".width(3.dp)"),
        )
        assertFalse(
            "BorderStroke draws the reported full-height side lines",
            composerBody.contains("BorderStroke"),
        )
        assertTrue(
            "card corners are 20dp per the device spec",
            composerBody.contains("RoundedCornerShape(20.dp)"),
        )
    }

    @Test
    fun `model pill lives only in the top bar and slash is a real slash chip`() {
        assertFalse(
            "composer must not duplicate the Model chip (top bar owns it)",
            composerBody.contains("onModelsClick"),
        )
        assertFalse(
            "slash control must never use the terminal >_ icon",
            composerBody.contains("DesignR.drawable.terminal"),
        )
        assertTrue(
            "slash control is a real `/` text chip",
            composerBody.contains("text = \"/\""),
        )
    }

    @Test
    fun `thinking pill shows only with at least two declared levels`() {
        assertTrue(
            "pill gate requires >= 2 levels",
            composerBody.contains("thinkingLevels.size >= 2"),
        )
    }

    @Test
    fun `workspace composer slot takes no weight of the screen`() {
        val workspace = source(
            "src/main/java/ai/kubedroid/feature/workspace/WorkspaceScreen.kt",
            "feature/workspace/src/main/java/ai/kubedroid/feature/workspace/WorkspaceScreen.kt",
        )
        val slot = workspace.substringAfter("Composer(").substringBefore("RawShellDrawer(")
        assertFalse(
            "the composer slot must not claim screen space via weight",
            slot.contains("weight("),
        )
        assertFalse(
            "the composer slot must not fillMaxSize",
            slot.contains("fillMaxSize"),
        )
    }

    @Test
    fun `feed is a full-bleed black stage`() {
        val feed = source(
            "src/main/java/ai/kubedroid/feature/workspace/FeedItems.kt",
            "feature/workspace/src/main/java/ai/kubedroid/feature/workspace/FeedItems.kt",
        )
        val chatFeed = feed.substringAfter("fun ChatFeed(").substringBefore("fun UserMessageRow")
        assertTrue(
            "feed stage must be full-bleed #000000",
            chatFeed.contains("Color(0xFF000000)"),
        )
        assertFalse(
            "feed must not draw side border lines",
            chatFeed.contains("BorderStroke") || chatChatBorder(chatFeed),
        )
    }

    private fun chatChatBorder(chatFeed: String): Boolean =
        chatFeed.contains(".border(")
}
