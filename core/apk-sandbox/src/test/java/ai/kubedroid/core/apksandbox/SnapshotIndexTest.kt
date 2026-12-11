package ai.kubedroid.core.apksandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotIndexTest {

    private fun raw(text: String = "") = SnapshotIndex.RawNode(
        cls = "TextView",
        text = text,
        desc = "",
        x = 0,
        y = 0,
        w = 100,
        h = 40,
        enabled = true,
        clickable = false,
        focused = false,
        editable = false,
    )

    @Test
    fun `refs are assigned sequentially in walk order`() {
        val snapshot = SnapshotIndex.build("com.example/.Main", listOf(raw("a"), raw("b"), raw("c")))
        assertEquals(listOf("@e1", "@e2", "@e3"), snapshot.nodes.map { it.ref })
        assertEquals("com.example/.Main", snapshot.activity)
        assertEquals("a", snapshot.nodes[0].text)
    }

    @Test
    fun `node cap keeps the snapshot bounded`() {
        val many = List(SnapshotIndex.MAX_NODES + 50) { raw("t$it") }
        val snapshot = SnapshotIndex.build("act", many)
        assertEquals(SnapshotIndex.MAX_NODES, snapshot.nodes.size)
        assertEquals("@e${SnapshotIndex.MAX_NODES}", snapshot.nodes.last().ref)
    }

    @Test
    fun `indexOf parses valid refs and rejects junk`() {
        assertEquals(7, SnapshotIndex.indexOf("@e7"))
        assertEquals(-1, SnapshotIndex.indexOf("@e0"))
        assertEquals(-1, SnapshotIndex.indexOf("@e"))
        assertEquals(-1, SnapshotIndex.indexOf("e7"))
        assertEquals(-1, SnapshotIndex.indexOf("@e7x"))
        assertEquals(-1, SnapshotIndex.indexOf(""))
    }

    @Test
    fun `wire round-trip preserves the whole snapshot`() {
        val snapshot = SnapshotIndex.build(
            "com.example/.Main",
            listOf(raw("hello").copy(desc = "greeting", clickable = true, x = 5)),
        )
        val restored = Snapshot.fromWire(snapshot.toWire())
        assertEquals(snapshot, restored)
    }

    @Test
    fun `display string is a numbered a11y list`() {
        val snapshot = SnapshotIndex.build(
            "com.example/.Main",
            listOf(raw("Hello"), raw("").copy(desc = "icon", cls = "ImageView", editable = true)),
        )
        val display = snapshot.toDisplayString()
        assertTrue(display.startsWith("activity com.example/.Main (2 nodes)"))
        assertTrue("@e1 TextView \"Hello\" [0,0][100,40]" in display)
        assertTrue("@e2 ImageView \"icon\" [0,0][100,40] editable" in display)
        assertFalse("no editable flag on the plain node", "@e1 TextView \"Hello\" [0,0][100,40] editable" in display)
    }
}
