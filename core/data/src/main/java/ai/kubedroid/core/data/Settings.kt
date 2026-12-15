package ai.kubedroid.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Persisted user preferences. Everything has an explicit default — no implicit state. */
data class UserSettings(
    val oledDark: Boolean,
    val dynamicColor: Boolean,
    val onboardingComplete: Boolean,
    val freeModeOnly: Boolean,
    /** Part 2: tactile feedback on pill/chip taps. */
    val hapticsEnabled: Boolean,
    /** Part 2: "Agent waiting for input" idle notification. */
    val idleNotification: Boolean,
    /** Part 2 terminal palette: `oled` | `opencode` | `catppuccin`. */
    val terminalTheme: String,
)

object SettingsDefaults {
    const val OLED_DARK = true
    const val DYNAMIC_COLOR = false
    const val ONBOARDING_COMPLETE = false

    /** P0-6: the no-login OpenCode Free catalog is ON by default. */
    const val FREE_MODE_ONLY = true
    const val HAPTICS_ENABLED = true
    const val IDLE_NOTIFICATION = true
    const val TERMINAL_THEME = "oled"

    fun defaultSettings(): UserSettings = UserSettings(
        oledDark = OLED_DARK,
        dynamicColor = DYNAMIC_COLOR,
        onboardingComplete = ONBOARDING_COMPLETE,
        freeModeOnly = FREE_MODE_ONLY,
        hapticsEnabled = HAPTICS_ENABLED,
        idleNotification = IDLE_NOTIFICATION,
        terminalTheme = TERMINAL_THEME,
    )
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kubedroid_settings",
)

private val KEY_OLED_DARK = booleanPreferencesKey("oled_dark")
private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
private val KEY_ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
private val KEY_FREE_MODE_ONLY = booleanPreferencesKey("free_mode_only")
private val KEY_HAPTICS = booleanPreferencesKey("haptics_enabled")
private val KEY_IDLE_NOTIFICATION = booleanPreferencesKey("idle_notification")
private val KEY_TERMINAL_THEME = stringPreferencesKey("terminal_theme")

class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<UserSettings> = dataStore.data
        .map { prefs ->
            UserSettings(
                oledDark = prefs[KEY_OLED_DARK] ?: SettingsDefaults.OLED_DARK,
                dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: SettingsDefaults.DYNAMIC_COLOR,
                onboardingComplete = prefs[KEY_ONBOARDING_COMPLETE]
                    ?: SettingsDefaults.ONBOARDING_COMPLETE,
                freeModeOnly = prefs[KEY_FREE_MODE_ONLY]
                    ?: SettingsDefaults.FREE_MODE_ONLY,
                hapticsEnabled = prefs[KEY_HAPTICS] ?: SettingsDefaults.HAPTICS_ENABLED,
                idleNotification = prefs[KEY_IDLE_NOTIFICATION]
                    ?: SettingsDefaults.IDLE_NOTIFICATION,
                terminalTheme = prefs[KEY_TERMINAL_THEME]
                    ?: SettingsDefaults.TERMINAL_THEME,
            )
        }
        .distinctUntilChanged()

    suspend fun setOledDark(enabled: Boolean) {
        dataStore.edit { it[KEY_OLED_DARK] = enabled }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setOnboardingComplete(complete: Boolean) {
        dataStore.edit { it[KEY_ONBOARDING_COMPLETE] = complete }
    }

    suspend fun setFreeModeOnly(enabled: Boolean) {
        dataStore.edit { it[KEY_FREE_MODE_ONLY] = enabled }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_HAPTICS] = enabled }
    }

    suspend fun setIdleNotification(enabled: Boolean) {
        dataStore.edit { it[KEY_IDLE_NOTIFICATION] = enabled }
    }

    suspend fun setTerminalTheme(theme: String) {
        dataStore.edit { it[KEY_TERMINAL_THEME] = theme }
    }
}

fun Context.settingsRepository(): SettingsRepository =
    SettingsRepository(settingsDataStore)
