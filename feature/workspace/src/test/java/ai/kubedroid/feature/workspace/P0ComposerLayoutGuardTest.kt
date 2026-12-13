package ai.kubedroid.feature.workspace

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-2 device-report guards + P2 B2 contract: the composer card must
 * WRAP its content height (never fill the screen), the accent stripe
 * must be drawn (never measured), the composer OWNS the Model chip and
 * the queue/context controls (B2), the slash control is a real `/`
 * chip, and the feed is a full-bleed #000000 stage.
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

    /** The root Surface's OWN modifier args only (inner rows use weight). */
    private val rootSurface: String by lazy {
        composerBody.substringAfter("Surface(").substringBefore("Row(")
    }

    @Test
    fun `composer root wraps height - never fillMaxSize fillMaxHeight or weight`() {
        assertFalse(
            "composer root must not use fillMaxSize()",
            rootSurface.contains("fillMaxSize("),
        )
        assertFalse(
            "the card must not use fillMaxHeight() — that is the giant-composer bug",
            rootSurface.contains("fillMaxHeight("),
        )
        assertFalse(
            "the root Surface must not claim a weight of the screen",
            rootSurface.contains(".weight("),
        )
        assertTrue(
            "root Surface must fill width and wrap content height",
            rootSurface.contains(".fillMaxWidth()"),
        )
        assertTrue(
            "the field keeps the 1–5 auto-line contract",
            composerBody.contains("maxLines = 5") && composerBody.contains("minLines = 1"),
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
    fun `composer owns the model chip queue and context ring - header does not`() {
        // P2 B2: the Model pill MOVED from the header into the composer.
        assertTrue(
            "composer must render the unified-picker ModelChip",
            composerBody.contains("ModelChip("),
        )
        assertTrue(
            "mid-reply queue chip with Send now",
            composerBody.contains("onSendQueued") && composerBody.contains("b2_send_now"),
        )
        assertTrue(
            "context window ring with compact action",
            composerBody.contains("ContextRing(") && composerBody.contains("onCompact"),
        )
        val topBar = source(
            "src/main/java/ai/kubedroid/feature/workspace/WorkspaceTopBar.kt",
            "feature/workspace/src/main/java/ai/kubedroid/feature/workspace/WorkspaceTopBar.kt",
        )
        assertFalse(
            "the header no longer hosts the model pill (B1 chat/runtime pill does)",
            topBar.contains("fun ModelPill("),
        )
        assertTrue(
            "slash control is a real `/` text chip",
            composerBody.contains("text = \"/\""),
        )
        assertFalse(
            "slash control must never use the terminal >_ icon",
            composerBody.contains("DesignR.drawable.terminal"),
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
        val slot = workspace.substringAfter("Composer(")
            .substringBefore("if (state.shellOpen)")
        assertFalse(
            "the composer slot must not claim screen space via weight",
            slot.contains("weight("),
        )
        assertFalse(
            "the composer slot must not fillMaxSize",
            slot.contains("fillMaxSize"),
        )
        assertTrue(
            "the permanent Raw shell bar is gone — Terminal is a bottom sheet",
            workspace.contains("TerminalSheet(") && !workspace.contains("RawShellDrawer("),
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
