package ai.kubedroid.core.sandbox

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import kotlinx.coroutines.flow.first

private val Context.bootstrapDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kubedroid_bootstrap",
)

/**
 * Durable bootstrap checkpoints: completed stages, chosen engine, pause
 * state and the last technical error. Survives process death so a killed
 * app resumes exactly where it stopped.
 */
class BootstrapStore(private val context: Context) {

    private object Keys {
        val COMPLETED = stringSetPreferencesKey("completed_stages")
        val STARTED = booleanPreferencesKey("started")
        val PAUSED = booleanPreferencesKey("paused")
        val ENGINE = stringPreferencesKey("engine")
        val ERROR_STAGE = stringPreferencesKey("error_stage")
        val ERROR_MESSAGE = stringPreferencesKey("error_message")
        val BUILD_PACK = booleanPreferencesKey("build_pack")
    }

    data class Snapshot(
        val completed: Set<String>,
        val started: Boolean,
        val paused: Boolean,
        val engine: EngineChoice?,
        val errorStage: BootstrapStage?,
        val errorMessage: String?,
        val buildPackEnabled: Boolean,
    )

    suspend fun read(): Snapshot {
        val prefs = context.bootstrapDataStore.data.first()
        return Snapshot(
            completed = prefs[Keys.COMPLETED] ?: emptySet(),
            started = prefs[Keys.STARTED] ?: false,
            paused = prefs[Keys.PAUSED] ?: false,
            engine = prefs[Keys.ENGINE]?.let { name ->
                EngineChoice.entries.firstOrNull { it.name == name }
            },
            errorStage = prefs[Keys.ERROR_STAGE]?.let { BootstrapStage.fromId(it) },
            errorMessage = prefs[Keys.ERROR_MESSAGE],
            buildPackEnabled = prefs[Keys.BUILD_PACK] ?: false,
        )
    }

    suspend fun markStarted() = context.bootstrapDataStore.edit {
        it[Keys.STARTED] = true
        it[Keys.PAUSED] = false
    }

    suspend fun markCompleted(stage: BootstrapStage) = context.bootstrapDataStore.edit {
        val done = it[Keys.COMPLETED] ?: emptySet()
        it[Keys.COMPLETED] = done + stage.id
        it.remove(Keys.ERROR_STAGE)
        it.remove(Keys.ERROR_MESSAGE)
    }

    suspend fun recordEngine(engine: EngineChoice) = context.bootstrapDataStore.edit {
        it[Keys.ENGINE] = engine.name
    }

    suspend fun recordError(stage: BootstrapStage, message: String) = context.bootstrapDataStore.edit {
        it[Keys.ERROR_STAGE] = stage.id
        it[Keys.ERROR_MESSAGE] = message.take(2_000)
    }

    suspend fun clearError() = context.bootstrapDataStore.edit {
        it.remove(Keys.ERROR_STAGE)
        it.remove(Keys.ERROR_MESSAGE)
    }

    suspend fun setPaused(paused: Boolean) = context.bootstrapDataStore.edit {
        it[Keys.PAUSED] = paused
    }

    suspend fun setBuildPack(enabled: Boolean) = context.bootstrapDataStore.edit {
        it[Keys.BUILD_PACK] = enabled
    }

    /** Test hook: wipes every checkpoint (used by the reset path in preflight). */
    suspend fun reset() = context.bootstrapDataStore.edit { it.clear() }

    companion object {
        /** Absolute location of the preferences file, for diagnostics. */
        fun file(context: Context): File =
            File(context.filesDir, "datastore/kubedroid_bootstrap.preferences_pb")
    }
}
