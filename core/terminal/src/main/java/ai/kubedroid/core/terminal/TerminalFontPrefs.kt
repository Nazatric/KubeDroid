package ai.kubedroid.core.terminal

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map

private val Context.terminalDataStore by preferencesDataStore(name = "terminal_prefs")

/**
 * Persisted terminal preferences — font size (pinch zoom) survives
 * restarts, per the Stage-2 contract (8–20sp recalculating cols/rows and
 * TIOCSWINSZ through [TerminalSession.resize]).
 */
class TerminalFontPrefs(private val context: Context) {

    val fontSizeSp: Flow<Float> = context.terminalDataStore.data.map { prefs ->
        prefs[KEY_FONT_SP] ?: TerminalLayout.DEFAULT_FONT_SP
    }

    suspend fun currentFontSizeSp(): Float =
        fontSizeSp.firstOrNull() ?: TerminalLayout.DEFAULT_FONT_SP

    suspend fun setFontSizeSp(value: Float) {
        context.terminalDataStore.edit { prefs ->
            prefs[KEY_FONT_SP] = TerminalLayout.clampFontSp(value)
        }
    }

    /** Part 2 terminal palette id (`oled` | `opencode` | `catppuccin`). */
    val themeIdFlow: Flow<String> = context.terminalDataStore.data.map { prefs ->
        prefs[KEY_THEME] ?: TerminalTheme.OLED.id
    }

    suspend fun currentThemeId(): String =
        themeIdFlow.firstOrNull() ?: TerminalTheme.OLED.id

    suspend fun setThemeId(id: String) {
        context.terminalDataStore.edit { prefs -> prefs[KEY_THEME] = id }
    }

    companion object {
        private val KEY_FONT_SP = floatPreferencesKey("font_size_sp")
        private val KEY_THEME = stringPreferencesKey("terminal_theme_id")
    }
}
