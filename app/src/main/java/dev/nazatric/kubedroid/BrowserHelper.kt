package dev.nazatric.kubedroid

import android.content.Context
import android.content.Intent
import android.net.Uri

object BrowserHelper {
    fun openHttps(context: Context, rawUrl: String): Boolean {
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return false
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return false
        val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }
}
