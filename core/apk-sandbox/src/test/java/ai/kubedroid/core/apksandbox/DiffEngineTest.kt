package ai.kubedroid.core.apksandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffEngineTest {

    private fun node(ref: String, text: String = "", x: Int = 0) = SnapshotNode(
        ref = ref,
        cls = "TextView",
        text = text,
        x = x,
        y = 0,
        w = 10,
        h = 10,
    )

    @Test
    fun `identical snapshots produce an empty diff`() {
        val a = Snapshot("act", listOf(node("@e1", "same")))
        val diff = DiffEngine.diff(a, a)
        assertTrue(diff.isEmpty())
        assertEquals(emptyList<String>(), diff.lines())
    }

    @Test
    fun `added removed and changed nodes render with the right signs`() {
        val before = Snapshot(
            "act",
            listOf(node("@e1", "keep"), node("@e2", "gone"), node("@e3", "old", x = 1)),
        )
        val after = Snapshot(
            "act",
            listOf(node("@e1", "keep"), node("@e3", "new", x = 9), node("@e4", "fresh")),
        )
        val diff = DiffEngine.diff(before, after)
        assertFalse(diff.isEmpty)
        val lines = diff.lines()
        assertEquals(listOf("-@e2 TextView \"gone\"", "+@e4 TextView \"fresh\""), lines.filter { it.startsWith("-") || it.startsWith("+") })
        val changed = lines.single { it.startsWith("~") }
        assertTrue(changed.startsWith("~@e3 TextView \"new\""))
        assertTrue("text change noted", "(text" in changed)
        assertTrue("bounds change noted", "bounds [1,0][10,10]->[9,0][10,10]" in changed)
    }

    @Test
    fun `purely positional changes count as changed not added`() {
        val before = Snapshot("act", listOf(node("@e1", "a")))
        val after = Snapshot("act", listOf(node("@e1", "a", x = 42)))
        val diff = DiffEngine.diff(before, after)
        assertTrue(diff.added.isEmpty())
        assertTrue(diff.removed.isEmpty())
        assertEquals(1, diff.changed.size)
    }

    @Test
    fun `activity header marks switches and steady state`() {
        assertEquals("activity com.a/.One", DiffEngine.activityHeader(null, "com.a/.One"))
        assertEquals("activity com.a/.One", DiffEngine.activityHeader("com.a/.One", "com.a/.One"))
        assertEquals(
            "activity com.a/.One -> com.b/.Two",
            DiffEngine.activityHeader("com.a/.One", "com.b/.Two"),
        )
    }
}
