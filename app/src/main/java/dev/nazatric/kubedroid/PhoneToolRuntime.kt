package dev.nazatric.kubedroid

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import dev.nazatric.kubedroid.agent.mcp.McpPhoneToolCallbacks
import dev.nazatric.kubedroid.agent.mcp.McpToolFilter
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun phoneToolNames(
    masterEnabled: Boolean,
    alerts: Boolean,
    workspaceFiles: Boolean,
    deviceInfo: Boolean,
    clipboard: Boolean,
    desktopControl: Boolean,
    filter: String,
): Set<String> {
    if (!masterEnabled) return emptySet()
    val names = buildSet {
        if (workspaceFiles) addAll(listOf("projects.list", "projects.files", "projects.read"))
        if (alerts) add("phone.alert")
        if (deviceInfo) add("phone.device_info")
        if (clipboard) addAll(listOf("phone.clipboard_read", "phone.clipboard_copy"))
        if (desktopControl) addAll(listOf("desktop.status", "desktop.open_app", "desktop.stop"))
    }
    val patterns = filter.split(',', '\n', ' ').map(String::trim).filter(String::isNotEmpty)
    return if (patterns.isEmpty()) names else names.filterTo(mutableSetOf()) { name -> patterns.any { McpToolFilter.matches(name, listOf(it)) } }
}

internal fun phoneToolCallbacks(
    context: Context,
    desktopCommand: (suspend (String) -> Pair<Boolean, String>)? = null,
): McpPhoneToolCallbacks = McpPhoneToolCallbacks(
    alert = { message ->
        val sent = showPhoneToolsTestNotification(context, message.take(120))
        JsonPrimitive(if (sent) "Alert sent" else "Notifications are off")
    },
    deviceInfo = {
        val battery = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val percent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        buildJsonObject {
            put("androidVersion", Build.VERSION.RELEASE ?: "Unknown")
            put("sdk", Build.VERSION.SDK_INT)
            percent?.let { put("batteryPercent", it) }
        }
    },
    clipboardRead = {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = clipboard?.primaryClip
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString().orEmpty() else ""
        buildJsonObject { put("text", text.take(16_384)) }
    },
    clipboardCopy = { text ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("KubeDroid", text.take(16_384)))
        JsonPrimitive("Text copied")
    },
    desktopStatus = {
        val result = desktopCommand?.invoke("status") ?: (false to "Desktop control is unavailable")
        if (!result.first) JsonPrimitive(result.second.take(240)) else {
            val installed = result.second.lineSequence().any { it.trim() == "INSTALLED" }
            val running = Regex("RUNNING (\\d+)").find(result.second)?.groupValues?.getOrNull(1)
            buildJsonObject {
                put("installed", installed)
                put("running", running != null)
                running?.let { put("port", it.toIntOrNull() ?: 0) }
            }
        }
    },
    desktopOpenApp = { app ->
        require(app in setOf("terminal", "browser", "files")) { "Choose terminal, browser, or files" }
        val result = desktopCommand?.invoke(app) ?: (false to "Desktop control is unavailable")
        JsonPrimitive(if (result.first) "Opened $app" else result.second.take(240))
    },
    desktopStop = {
        val result = desktopCommand?.invoke("stop") ?: (false to "Desktop control is unavailable")
        JsonPrimitive(if (result.first) "Desktop stopped" else result.second.take(240))
    },
)
