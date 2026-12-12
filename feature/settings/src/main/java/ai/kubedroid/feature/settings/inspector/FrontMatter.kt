package ai.kubedroid.feature.settings.inspector

/**
 * Parsed YAML frontmatter of a `SKILL.md`. The parser is intentionally a
 * strict YAML subset: fences plus `key: value` pairs (single/double quoted
 * scalars and folded/literal block scalars). Anything else is reported as
 * [malformed] with the exact reason — the Skills tab shows it verbatim.
 */
data class FrontMatter(
    val name: String?,
    val description: String?,
    val version: String?,
    val malformed: Boolean,
    val error: String? = null,
    /** Optional `source:` frontmatter key (skill origin for the viewer chips). */
    val source: String? = null,
)

object FrontMatterParser {

    private val blockMarkers = setOf(">", "|", ">-", "|-", ">+", "|+")

    fun parse(text: String): FrontMatter {
        val lines = text.replace("\r\n", "\n").lines()
        if (lines.isEmpty() || lines[0].trim() != "---") {
            return FrontMatter(null, null, null, malformed = true, error = "missing opening --- fence")
        }
        var end = -1
        for (i in 1 until lines.size) {
            if (lines[i].trim() == "---") {
                end = i
                break
            }
        }
        if (end < 0) {
            return FrontMatter(null, null, null, malformed = true, error = "missing closing --- fence")
        }

        var name: String? = null
        var description: String? = null
        var version: String? = null
        var source: String? = null
        var i = 1
        while (i < end) {
            val line = lines[i]
            if (line.isBlank() || line.trimStart().startsWith("#")) {
                i++
                continue
            }
            val colon = line.indexOf(':')
            if (colon <= 0) {
                return FrontMatter(name, description, version, malformed = true, error = "line ${i + 1}: expected 'key: value'")
            }
            val key = line.take(colon).trim()
            var value = line.drop(colon + 1).trim()
            if (value in blockMarkers) {
                val block = StringBuilder()
                var j = i + 1
                while (j < end && (lines[j].isBlank() || lines[j].startsWith(" ") || lines[j].startsWith("\t"))) {
                    if (block.isNotEmpty()) {
                        block.append(if (value.startsWith(">")) " " else "\n")
                    }
                    block.append(lines[j].trim())
                    j++
                }
                value = block.toString().trim()
                i = j - 1
            } else {
                value = value.removeSurrounding("\"").removeSurrounding("'")
            }
            when (key) {
                "name" -> name = value.ifBlank { null }
                "description" -> description = value.ifBlank { null }
                "version" -> version = value.ifBlank { null }
                "source" -> source = value.ifBlank { null }
                // Unknown keys are legal YAML — ignored, not malformed.
            }
            i++
        }
        if (name == null) {
            return FrontMatter(null, description, version, malformed = true, error = "frontmatter missing 'name'", source = source)
        }
        return FrontMatter(name, description, version, malformed = false, source = source)
    }
}
