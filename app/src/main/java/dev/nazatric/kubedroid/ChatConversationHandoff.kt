package dev.nazatric.kubedroid

/** Builds a compact transcript for handing an existing chat to a different ACP agent. */
internal object ChatConversationHandoff {
    private const val MAX_MESSAGES = 24
    private const val MAX_CHARACTERS = 8_000

    fun build(messages: List<ChatLine>): String? {
        val visible = messages.asSequence()
            .filter { it.text.isNotBlank() }
            .toList()
            .takeLast(MAX_MESSAGES)
        if (visible.isEmpty()) return null
        val transcript = buildString {
            append("Conversation handoff context. Keep this history in mind and answer the new user request at the end. Do not repeat the transcript.\n\n")
            visible.forEach { line ->
                append(if (line.assistant) "Assistant" else "User")
                append(": ")
                append(line.text.trim())
                append("\n\n")
            }
        }
        return transcript.takeLast(MAX_CHARACTERS)
    }
}
