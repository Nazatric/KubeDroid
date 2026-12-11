package ai.kubedroid.core.apksandbox

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The `@eN` snapshot model: a view-tree walk flattened into numbered
 * nodes with stable per-snapshot refs. Pure JVM — [SnapshotIndex] assigns
 * refs and serializes; the Android side only produces [SnapshotNode]s.
 *
 * Refs are positional (depth-first order), which is what the spec means by
 * "stable refs": between two snapshots of the same screen the same node
 * keeps its number, so `apk_tap @e7` and +/-/~ diffs line up.
 */
@Serializable
data class SnapshotNode(
    val ref: String,
    /** Class name shortened to the leaf (e.g. `TextView`). */
    val cls: String,
    /** Visible text, if any. */
    val text: String = "",
        /** Content description, if any. */
    val desc: String = "",
    /** Bounds in window pixels: x, y, w, h. */
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 0,
    val h: Int = 0,
    val enabled: Boolean = true,
    val clickable: Boolean = false,
    val focused: Boolean = false,
    /** True when the node can receive text input (EditText family). */
    val editable: Boolean = false,
) {
    val bounds: String get() = "[$x,$y][$w,$h]"
}

@Serializable
data class Snapshot(
    /** Resumed activity component (guest), e.g. `com.example/.MainActivity`. */
    val activity: String,
    val nodes: List<SnapshotNode>,
) {
    fun toWire(): String =
        Json.encodeToString(SnapshotWire.serializer(), SnapshotWire(activity, nodes))

    companion object {
        fun fromWire(wire: String): Snapshot =
            Json.decodeFromString(SnapshotWire.serializer(), wire).let {
                Snapshot(it.activity, it.nodes)
            }
    }
}

/** Wire shape kept separate so [Snapshot] itself stays a plain data holder. */
@Serializable
private data class SnapshotWire(val activity: String, val nodes: List<SnapshotNode>)

/** The `@eN` a11y list exactly as the MCP tools surface it. */
fun Snapshot.toDisplayString(): String = buildString {
    appendLine("activity $activity (${nodes.size} nodes)")
    for (node in nodes) {
        append(node.ref).append(' ').append(node.cls)
        val text = node.text.ifBlank { node.desc }
        if (text.isNotBlank()) append(" \"").append(text.take(60)).append('"')
        append(' ').append(node.bounds)
        if (node.focused) append(" focused")
        if (node.editable) append(" editable")
        if (node.clickable) append(" clickable")
        if (!node.enabled) append(" disabled")
        appendLine()
    }
}

/**
 * Ref assignment + serialization. Depth-first over the produced node list;
 * [MAX_NODES] caps pathological trees so the <10 ms budget holds.
 */
object SnapshotIndex {
    const val MAX_NODES = 600

    /** A node as produced by the Android walker (ref assigned later). */
    data class RawNode(
        val cls: String,
        val text: String,
        val desc: String,
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val enabled: Boolean,
        val clickable: Boolean,
        val focused: Boolean,
        val editable: Boolean,
    )

    /** Assigns `@e1..@eN` in walk order (capped at [MAX_NODES]). */
    fun build(activity: String, raw: List<RawNode>): Snapshot = Snapshot(
        activity = activity,
        nodes = raw.take(MAX_NODES).mapIndexed { index, node ->
            SnapshotNode(
                ref = "@e${index + 1}",
                cls = node.cls,
                text = node.text,
                desc = node.desc,
                x = node.x,
                y = node.y,
                w = node.w,
                h = node.h,
                enabled = node.enabled,
                clickable = node.clickable,
                focused = node.focused,
                editable = node.editable,
            )
        },
    )

    /** Parses an `@eN` ref back to its 1-based index; -1 when malformed. */
    fun indexOf(ref: String): Int =
        if (REF.matches(ref)) ref.drop(2).toInt() else -1

    private val REF = Regex("^@e[1-9][0-9]*$")
}
