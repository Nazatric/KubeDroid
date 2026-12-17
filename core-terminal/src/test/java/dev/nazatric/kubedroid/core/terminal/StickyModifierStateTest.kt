package dev.nazatric.kubedroid.core.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickyModifierStateTest {
    @Test
    fun ctrlAndAltArmAndApplyToOneKeypress() {
        val modifiers = StickyModifierState()
        modifiers.toggleCtrl()
        assertTrue(modifiers.isCtrlActive())
        assertEquals(StickyModifierState.CTRL_MASK, modifiers.modifierMaskAndConsume())
        assertFalse(modifiers.isCtrlActive())

        modifiers.toggleAlt()
        assertTrue(modifiers.isAltActive())
        assertEquals(StickyModifierState.ALT_MASK, modifiers.modifierMaskAndConsume())
        assertFalse(modifiers.isAltActive())
    }

    @Test
    fun togglingArmedKeyAgainTurnsItOff() {
        val modifiers = StickyModifierState()
        modifiers.toggleCtrl()
        modifiers.toggleCtrl()
        modifiers.toggleAlt()
        modifiers.toggleAlt()
        assertEquals(0, modifiers.modifierMaskAndConsume())
    }

    @Test
    fun ctrlAndAltCanBeArmedTogetherAndAreConsumedTogether() {
        val modifiers = StickyModifierState()
        modifiers.toggleCtrl()
        modifiers.toggleAlt()
        assertEquals(StickyModifierState.CTRL_MASK or StickyModifierState.ALT_MASK, modifiers.modifierMaskAndConsume())
        assertFalse(modifiers.isCtrlActive())
        assertFalse(modifiers.isAltActive())
    }

    @Test
    fun ctrlCUsesTheTerminalInterruptByte() {
        assertArrayEquals(byteArrayOf(0x03), StickyModifierState.controlCBytes())
    }
}
