package com.anipresence.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.syncQueueDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sync_queue",
)

/**
 * Durable queue of progress updates, persisted with Preferences DataStore.
 *
 * Entries survive process death and are retroactively deduplicated by
 * (provider, anime id), keeping the highest episode.
 */
class PendingUpdateStore(context: Context) {
    private val dataStore = context.applicationContext.syncQueueDataStore

    val pending: Flow<List<PendingUpdate>> = dataStore.data
        .catch { throwable ->
            if (throwable is IOException) {
                emit(emptyPreferences())
            } else {
                throw throwable
            }
        }
        .map { preferences -> SyncQueueCodec.decode(preferences[PENDING_KEY]) }

    suspend fun upsert(update: PendingUpdate) {
        dataStore.edit { preferences ->
            val current = SyncQueueCodec.decode(preferences[PENDING_KEY])
            val merged = current
                .filterNot {
                    it.provider == update.provider && it.animeId == update.animeId
                } + update
            preferences[PENDING_KEY] = SyncQueueCodec.encode(merged)
        }
    }

    suspend fun remove(provider: String, animeId: Long) {
        dataStore.edit { preferences ->
            val current = SyncQueueCodec.decode(preferences[PENDING_KEY])
            preferences[PENDING_KEY] = SyncQueueCodec.encode(
                current.filterNot { it.provider == provider && it.animeId == animeId },
            )
        }
    }

    suspend fun markAttempt(provider: String, animeId: Long, error: String?) {
        dataStore.edit { preferences ->
            val current = SyncQueueCodec.decode(preferences[PENDING_KEY])
            preferences[PENDING_KEY] = SyncQueueCodec.encode(
                current.map { update ->
                    if (update.provider == provider && update.animeId == animeId) {
                        update.copy(attempts = update.attempts + 1, lastError = error)
                    } else {
                        update
                    }
                },
            )
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences -> preferences.remove(PENDING_KEY) }
    }

    private companion object {
        val PENDING_KEY = stringPreferencesKey("pending_updates")
    }
}
