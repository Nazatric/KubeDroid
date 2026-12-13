package ai.kubedroid.core.sandbox

/**
 * Host-side half of the quick-bar "+Attach" flow: a picked file travels
 * into the guest at [/workspace/inbox] over a throwaway pipe child
 * (`base64 -d` — sessiond's OP_WRITE is UTF-8 text, so the payload is
 * base64 to stay binary-safe), and the terminal gets an `@path` mention
 * through bracketed paste.
 *
 * Everything here is pure string work so the shell quoting and the frame
 * chunking are unit-testable without a guest.
 */
object InboxAttach {

    /** Guest directory the workspace bind and Stage-3 mounts populate. */
    const val DIR: String = "/workspace/inbox"

    /** Attach cap — larger picks are rejected before reading. */
    const val MAX_BYTES: Long = 8L * 1024 * 1024

    /**
     * Per-write cap for OP_WRITE frames: the base64 payload must stay well
     * under SessionCodec.MAX_PAYLOAD (32 KB) after the b64 expansion and
     * frame envelope.
     */
    const val CHUNK_B64: Int = 16 * 1024

    /**
     * Reduces a display name to a shell-safe basename: path components
     * are dropped, anything outside `[A-Za-z0-9._-]` becomes `_`, the
     * result is capped at 96 chars, and dot-only names fall back to
     * `attach` (never `.` / `..`).
     */
    fun sanitize(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = buildString(base.length.coerceAtMost(96)) {
            for (c in base) {
                if (length >= 96) break
                append(if (c.isLetterOrDigit() || c == '.' || c == '_' || c == '-') c else '_')
            }
        }
        return if (cleaned.isEmpty() || cleaned.all { it == '.' }) "attach" else cleaned
    }

    /**
     * `sh -c` script that prints the unique destination path (first free
     * `name`, then `2-name`, `3-name`, …). The name is sanitized first, so
     * it is always safe inside the single quotes.
     */
    fun uniquePathScript(rawName: String): String {
        val name = sanitize(rawName)
        // Kotlin interpolates $DIR/$name; the shell's own $d/$n/$i/$f are
        // escaped so they survive verbatim into the -c script.
        return "d=$DIR; mkdir -p \"\$d\"; n='$name'; f=\"\$d/\$n\"; i=2; " +
            "while [ -e \"\$f\" ]; do f=\"\$d/\$i-\$n\"; i=\$((i+1)); done; " +
            "printf '%s\\n' \"\$f\""
    }

    /** Splits a base64 stream into OP_WRITE-sized chunks (concat-stable). */
    fun chunkB64(b64: String, size: Int = CHUNK_B64): List<String> {
        if (b64.isEmpty()) return emptyList()
        return b64.chunked(size)
    }
}
