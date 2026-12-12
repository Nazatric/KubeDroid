package ai.kubedroid.core.data

import android.content.Context

/**
 * Phase C2 — optional device-folder access.
 *
 * Default state is the isolated sandbox (`/workspace`, zero /sdcard).
 * When the user grants `MANAGE_EXTERNAL_STORAGE` and picks a folder tree
 * with the system picker, the decoded HOST path of exactly that folder
 * is persisted here and bound into the guest at `/workspace/project`
 * (shroot `--bind-create` / PRoot `-b`). "Switch back to isolated
 * sandbox" clears it — the bind never widens to any other path.
 *
 * Non-secret configuration (a folder path, not a credential) — plain
 * SharedPreferences, same storage family as [VaultStore].
 */
class WorkspaceFolderStore(context: Context) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Host path of the picked folder, or null (isolated sandbox). */
    var hostPath: String?
        get() = prefs.getString(KEY_HOST, null)
        set(value) {
            prefs.edit().apply {
                if (value == null) remove(KEY_HOST) else putString(KEY_HOST, value)
            }.apply()
        }

    fun clear() {
        hostPath = null
    }

    private companion object {
        const val FILE = "kubedroid_workspace_folder"
        const val KEY_HOST = "host_path"
    }
}

/**
 * Decodes an `ACTION_OPEN_DOCUMENT_TREE` URI
 * (`content://…/tree/primary%3ADocuments%2Ffoo`) into the absolute host
 * path the container bind needs. Pure string parsing — unit tested on
 * the JVM without android.net.Uri.
 *
 * Returns null for anything that is not a document-tree URI (never a
 * guess: a wrong path would silently break the bind).
 */
fun hostPathFromTreeUri(treeUri: String): String? {
    if (!treeUri.startsWith("content://")) return null
    val marker = "/tree/"
    val start = treeUri.indexOf(marker)
    if (start < 0) return null
    val encoded = treeUri.substring(start + marker.length)
        .substringBefore('/')
        .substringBefore('?')
    if (encoded.isEmpty()) return null
    val treeId = decodePercent(encoded)
    if (treeId.isEmpty()) return null
    val volume = treeId.substringBefore(':')
    val rest = treeId.substringAfter(':', missingDelimiterValue = "")
    if (volume.isEmpty()) return null
    val base = if (volume == "primary") {
        PRIMARY_BASE
    } else {
        "/storage/$volume"
    }
    val trimmed = rest.trim('/')
    return if (trimmed.isEmpty()) base else "$base/$trimmed"
}

private const val PRIMARY_BASE = "/storage/emulated/0"

/** Minimal %XX decoder (Uri.decode equivalent without android.net). */
private fun decodePercent(input: String): String = buildString {
    var i = 0
    while (i < input.length) {
        val c = input[i]
        if (c == '%' && i + 2 < input.length) {
            val hi = Character.digit(input[i + 1], 16)
            val lo = Character.digit(input[i + 2], 16)
            if (hi >= 0 && lo >= 0) {
                append(((hi shl 4) or lo).toChar())
                i += 3
                continue
            }
        }
        append(c)
        i++
    }
}
