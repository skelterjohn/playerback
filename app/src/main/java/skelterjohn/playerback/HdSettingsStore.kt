package skelterjohn.playerback

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.hdSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "hd_settings",
)

object HdSettingsStore {
    private val hdEnabledKey = booleanPreferencesKey("hd_enabled")

    const val DEFAULT_HD_ENABLED = false

    fun hdEnabledFlow(context: Context): Flow<Boolean> {
        return context.hdSettingsDataStore.data.map { preferences ->
            preferences[hdEnabledKey] ?: DEFAULT_HD_ENABLED
        }
    }

    suspend fun loadHdEnabled(context: Context): Boolean {
        return hdEnabledFlow(context).first()
    }

    suspend fun saveHdEnabled(context: Context, enabled: Boolean) {
        context.hdSettingsDataStore.edit { preferences ->
            preferences[hdEnabledKey] = enabled
        }
    }
}
