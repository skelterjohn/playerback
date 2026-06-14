package skelterjohn.playerback

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.durationDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "duration_settings",
)

object DurationStore {
    private val clipSecondsKey = intPreferencesKey("clip_seconds")

    const val DEFAULT_SECONDS = 30

    fun clipSecondsFlow(context: Context): Flow<Int> {
        return context.durationDataStore.data.map { preferences ->
            (preferences[clipSecondsKey] ?: DEFAULT_SECONDS)
                .coerceIn(SecondsDialMin, SecondsDialMax)
        }
    }

    suspend fun loadClipSeconds(context: Context): Int {
        return clipSecondsFlow(context).first()
    }

    suspend fun saveClipSeconds(context: Context, seconds: Int) {
        val clamped = seconds.coerceIn(SecondsDialMin, SecondsDialMax)
        context.durationDataStore.edit { preferences ->
            preferences[clipSecondsKey] = clamped
        }
    }
}
