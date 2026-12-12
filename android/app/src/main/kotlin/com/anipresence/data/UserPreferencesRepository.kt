package com.anipresence.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ui_preferences",
)

/**
 * Persists real, local preferences with Preferences DataStore.
 *
 * Credentials never live here: OAuth tokens are encrypted by
 * `SecureTokenStore`. Client IDs are public identifiers, not secrets.
 */
class UserPreferencesRepository(context: Context) {
    private val dataStore = context.applicationContext.userPreferencesDataStore

    private fun booleanPreference(key: Preferences.Key<Boolean>, default: Boolean): Flow<Boolean> =
        readableData().map { preferences -> preferences[key] ?: default }

    private fun stringPreference(key: Preferences.Key<String>): Flow<String> =
        readableData().map { preferences -> preferences[key].orEmpty() }

    private fun readableData(): Flow<Preferences> = dataStore.data.catch { throwable ->
        if (throwable is IOException) {
            emit(emptyPreferences())
        } else {
            throw throwable
        }
    }

    private suspend fun setBoolean(key: Preferences.Key<Boolean>, value: Boolean) {
        dataStore.edit { preferences -> preferences[key] = value }
    }

    private suspend fun setString(key: Preferences.Key<String>, value: String) {
        dataStore.edit { preferences -> preferences[key] = value }
    }

    val showNormalizationPanel: Flow<Boolean> =
        booleanPreference(SHOW_NORMALIZATION_PANEL, true)

    suspend fun setShowNormalizationPanel(show: Boolean) =
        setBoolean(SHOW_NORMALIZATION_PANEL, show)

    val anilistClientId: Flow<String> = stringPreference(ANILIST_CLIENT_ID)

    suspend fun setAnilistClientId(value: String) = setString(ANILIST_CLIENT_ID, value.trim())

    val malClientId: Flow<String> = stringPreference(MAL_CLIENT_ID)

    suspend fun setMalClientId(value: String) = setString(MAL_CLIENT_ID, value.trim())

    /** Playback detection master switch. */
    val detectionEnabled: Flow<Boolean> = booleanPreference(DETECTION_ENABLED, true)

    suspend fun setDetectionEnabled(value: Boolean) = setBoolean(DETECTION_ENABLED, value)

    /** Automatically push detected progress to connected providers. */
    val autoSyncEnabled: Flow<Boolean> = booleanPreference(AUTO_SYNC_ENABLED, true)

    suspend fun setAutoSyncEnabled(value: Boolean) = setBoolean(AUTO_SYNC_ENABLED, value)

    /** Mark an entry completed when the last known episode is reached. */
    val autoCompleteEnabled: Flow<Boolean> = booleanPreference(AUTO_COMPLETE_ENABLED, true)

    suspend fun setAutoCompleteEnabled(value: Boolean) =
        setBoolean(AUTO_COMPLETE_ENABLED, value)

    /** Discord presence for detected anime. */
    val discordPresenceEnabled: Flow<Boolean> = booleanPreference(DISCORD_PRESENCE_ENABLED, false)

    suspend fun setDiscordPresenceEnabled(value: Boolean) =
        setBoolean(DISCORD_PRESENCE_ENABLED, value)

    /** Presence for detected YouTube Music playback. */
    val musicPresenceEnabled: Flow<Boolean> = booleanPreference(MUSIC_PRESENCE_ENABLED, false)

    suspend fun setMusicPresenceEnabled(value: Boolean) =
        setBoolean(MUSIC_PRESENCE_ENABLED, value)

    /** Path of a reachable Discord IPC socket, for advanced/desktop setups. */
    val discordSocketPath: Flow<String> = stringPreference(DISCORD_SOCKET_PATH)

    suspend fun setDiscordSocketPath(value: String) = setString(DISCORD_SOCKET_PATH, value.trim())

    /** Public Discord application ID used for the IPC handshake. */
    val discordApplicationId: Flow<String> = stringPreference(DISCORD_APPLICATION_ID)

    suspend fun setDiscordApplicationId(value: String) =
        setString(DISCORD_APPLICATION_ID, value.trim())

    private companion object {
        val SHOW_NORMALIZATION_PANEL = booleanPreferencesKey("show_normalization_panel")
        val ANILIST_CLIENT_ID = stringPreferencesKey("anilist_client_id")
        val MAL_CLIENT_ID = stringPreferencesKey("mal_client_id")
        val DETECTION_ENABLED = booleanPreferencesKey("detection_enabled")
        val AUTO_SYNC_ENABLED = booleanPreferencesKey("auto_sync_enabled")
        val AUTO_COMPLETE_ENABLED = booleanPreferencesKey("auto_complete_enabled")
        val DISCORD_PRESENCE_ENABLED = booleanPreferencesKey("discord_presence_enabled")
        val MUSIC_PRESENCE_ENABLED = booleanPreferencesKey("music_presence_enabled")
        val DISCORD_SOCKET_PATH = stringPreferencesKey("discord_socket_path")
        val DISCORD_APPLICATION_ID = stringPreferencesKey("discord_application_id")
    }
}
