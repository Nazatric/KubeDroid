package dev.nazatric.kubedroid.core.terminal

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.connectbot.terminal.ModifierManager

/** One-shot on-screen Ctrl and Alt keys compatible with termlib 0.4.0. */
class StickyModifierState : ModifierManager {
    data class Snapshot(val ctrl: Boolean = false, val alt: Boolean = false)

    private val mutableSnapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = mutableSnapshot.asStateFlow()

    @Synchronized
    fun toggleCtrl() {
        mutableSnapshot.value = mutableSnapshot.value.copy(ctrl = !mutableSnapshot.value.ctrl)
    }

    @Synchronized
    fun toggleAlt() {
        mutableSnapshot.value = mutableSnapshot.value.copy(alt = !mutableSnapshot.value.alt)
    }

    @Synchronized
    override fun isCtrlActive(): Boolean = mutableSnapshot.value.ctrl

    @Synchronized
    override fun isAltActive(): Boolean = mutableSnapshot.value.alt

    override fun isShiftActive(): Boolean = false

    @Synchronized
    override fun clearTransients() {
        mutableSnapshot.value = Snapshot()
    }

    @Synchronized
    fun modifierMaskAndConsume(): Int {
        val current = mutableSnapshot.value
        val mask = (if (current.ctrl) CTRL_MASK else 0) or
            (if (current.alt) ALT_MASK else 0)
        clearTransients()
        return mask
    }

    companion object {
        const val CTRL_MASK = 4
        const val ALT_MASK = 2
        fun controlCBytes(): ByteArray = byteArrayOf(0x03)
    }
}
