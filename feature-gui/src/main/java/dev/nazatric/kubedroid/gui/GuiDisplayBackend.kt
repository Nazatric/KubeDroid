package dev.nazatric.kubedroid.gui

/** UI-facing display contract. Implementations may later be replaced without changing Screen UI. */
interface GuiDisplayBackend : AutoCloseable {
    val state: kotlinx.coroutines.flow.StateFlow<GuiConnectionState>
    val frameState: kotlinx.coroutines.flow.StateFlow<GuiFrameSnapshot>
    suspend fun connect(host: String, port: Int, password: String)
    fun setVisible(visible: Boolean)
    fun pointer(buttonMask: Int, x: Int, y: Int)
    fun key(down: Boolean, keysym: Int)
    fun disconnect()
}

data class GuiFrameSnapshot(val width: Int = 0, val height: Int = 0, val argb: IntArray = intArrayOf(), val generation: Long = 0)

/** Keep decoded and Android bitmap allocations bounded, including malformed remote dimensions. */
internal fun isSupportedGuiFrame(width: Int, height: Int): Boolean =
    width in 1..MAX_GUI_FRAME_DIMENSION && height in 1..MAX_GUI_FRAME_DIMENSION &&
        width.toLong() * height.toLong() <= MAX_GUI_FRAME_PIXELS

internal const val MAX_GUI_FRAME_DIMENSION = 4_096
internal const val MAX_GUI_FRAME_PIXELS = 2_500_000L

sealed interface GuiConnectionState {
    data object DISCONNECTED : GuiConnectionState
    data object CONNECTING : GuiConnectionState
    data object CONNECTED : GuiConnectionState
    data class ERROR(val userMessage: String) : GuiConnectionState
}
