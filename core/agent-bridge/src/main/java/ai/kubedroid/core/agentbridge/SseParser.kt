package ai.kubedroid.core.agentbridge

/**
 * Incremental Server-Sent Events parser. Feed it raw lines; a completed frame
 * (terminated by a blank line) is returned from [feed] or [end]. Multi-line
 * `data:` fields are joined with '\n' per the SSE specification.
 */
data class SseFrame(
    val event: String?,
    val data: String,
    val id: String?,
)

class SseParser {
    private var event: String? = null
    private var id: String? = null
    private val data = StringBuilder()

    /** Returns the completed frame when [line] terminates one, else null. */
    fun feed(line: String): SseFrame? {
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(":")) return null // comment / keep-alive
        val colon = line.indexOf(':')
        val field: String
        var value: String
        if (colon < 0) {
            field = line
            value = ""
        } else {
            field = line.substring(0, colon)
            value = line.substring(colon + 1)
            if (value.startsWith(" ")) value = value.substring(1)
        }
        when (field) {
            "event" -> event = value
            "id" -> id = value
            "data" -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(value)
            }
            "retry" -> Unit
        }
        return null
    }

    /** Flushes a frame that was not terminated by a blank line (stream EOF). */
    fun end(): SseFrame? = dispatch()

    private fun dispatch(): SseFrame? {
        if (data.isEmpty()) {
            event = null
            return null
        }
        val frame = SseFrame(event, data.toString(), id)
        event = null
        id = null
        data.setLength(0)
        return frame
    }
}
