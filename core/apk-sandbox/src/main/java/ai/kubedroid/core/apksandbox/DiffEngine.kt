package ai.kubedroid.core.apksandbox

/**
 * The `+`/`-`/`~` diff between two snapshots: which `@eN` refs appeared,
 * disappeared, or changed (text/bounds/flags). Pure JVM, unit tested —
 * the tool handlers only format [Diff.lines] into the response payload.
 *
 * Refs are positional, so a changed tree shifts numbers; that is
 * intentional (the spec's diff is ref-keyed, not identity-keyed): the
 * consumer re-reads the fresh snapshot after any diff.
 */
object DiffEngine {

    data class Diff(
        val added: List<SnapshotNode>,
        val removed: List<SnapshotNode>,
        val changed: List<Pair<SnapshotNode, SnapshotNode>>,
    ) {
        val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty() && changed.isEmpty()

        /** Rendered `-`/`+`/`~` lines, oldest signal first. */
        fun lines(): List<String> = buildList {
            for (node in removed) add("-${node.ref} ${node.cls}${label(node)}")
            for (node in added) add("+${node.ref} ${node.cls}${label(node)}")
            for ((before, after) in changed) {
                add("~${after.ref} ${after.cls}${label(after)}${changeDetail(before, after)}")
            }
        }

        private fun label(node: SnapshotNode): String {
            val text = node.text.ifBlank { node.desc }
            return if (text.isBlank()) "" else " \"${text.take(60)}\""
        }

        private fun changeDetail(before: SnapshotNode, after: SnapshotNode): String {
            val changes = mutableListOf<String>()
            if (before.text != after.text || before.desc != after.desc) changes += "text"
            if (before.x != after.x || before.y != after.y ||
                before.w != after.w || before.h != after.h
            ) {
                changes += "bounds ${before.bounds}->${after.bounds}"
            }
            if (before.enabled != after.enabled) changes += "enabled=${after.enabled}"
            if (before.clickable != after.clickable) changes += "clickable=${after.clickable}"
            if (before.focused != after.focused) changes += "focused=${after.focused}"
            return if (changes.isEmpty()) "" else " (" + changes.joinToString(", ") + ")"
        }
    }

    /** Ref-keyed diff of two snapshots of the same activity. */
    fun diff(before: Snapshot, after: Snapshot): Diff {
        val beforeByRef = before.nodes.associateBy { it.ref }
        val afterByRef = after.nodes.associateBy { it.ref }
        val added = after.nodes.filter { it.ref !in beforeByRef }
        val removed = before.nodes.filter { it.ref !in afterByRef }
        val changed = after.nodes.mapNotNull { afterNode ->
            val beforeNode = beforeByRef[afterNode.ref] ?: return@mapNotNull null
            if (beforeNode == afterNode) null else beforeNode to afterNode
        }
        return Diff(added, removed, changed)
    }

    /** Header line emitted when the diff crosses an activity switch. */
    fun activityHeader(before: String?, after: String): String =
        if (before == null || before == after) "activity $after"
        else "activity $before -> $after"
}
