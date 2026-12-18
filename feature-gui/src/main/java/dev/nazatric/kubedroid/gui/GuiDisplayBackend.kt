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

sealed interface GuiConnectionState {
    data object DISCONNECTED : GuiConnectionState
    data object CONNECTING : GuiConnectionState
    data object CONNECTED : GuiConnectionState
    data class ERROR(val userMessage: String) : GuiConnectionState
}
