package com.anipresence.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ui_preferences",
)

/**
 * Persists real, local UI preferences with Preferences DataStore.
 *
 * The only stored value controls visibility of Home's normalization panel.
 * No account tokens, credentials, or pretend playback-detection settings are
 * read or written here. A missing value defaults to showing the panel.
 */
class UserPreferencesRepository(context: Context) {
    private val dataStore = context.applicationContext.userPreferencesDataStore

    val showNormalizationPanel: Flow<Boolean> = dataStore.data
        .catch { throwable ->
            if (throwable is IOException) {
                emit(emptyPreferences())
            } else {
                throw throwable
            }
        }
        .map { preferences ->
            preferences[SHOW_NORMALIZATION_PANEL] ?: true
        }

    suspend fun setShowNormalizationPanel(show: Boolean) {
        dataStore.edit { preferences ->
            preferences[SHOW_NORMALIZATION_PANEL] = show
        }
    }

    private companion object {
        val SHOW_NORMALIZATION_PANEL = booleanPreferencesKey("show_normalization_panel")
    }
}
