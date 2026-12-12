package ai.kubedroid.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsDefaultsTest {

    @Test
    fun defaults_matchTheBrandContract() {
        // Chart: OLED dark is the default canvas; Material You is opt-in;
        // onboarding starts unfinished.
        assertTrue(SettingsDefaults.OLED_DARK)
        assertFalse(SettingsDefaults.DYNAMIC_COLOR)
        assertFalse(SettingsDefaults.ONBOARDING_COMPLETE)
        // P0-6: No-Login Free Mode toggle ships ON.
        assertTrue(SettingsDefaults.FREE_MODE_ONLY)
    }

    @Test
    fun defaultSettings_isBuiltFromTheConstants() {
        val settings = SettingsDefaults.defaultSettings()
        assertEquals(settings.oledDark, SettingsDefaults.OLED_DARK)
        assertEquals(settings.dynamicColor, SettingsDefaults.DYNAMIC_COLOR)
        assertEquals(settings.onboardingComplete, SettingsDefaults.ONBOARDING_COMPLETE)
    }
}
