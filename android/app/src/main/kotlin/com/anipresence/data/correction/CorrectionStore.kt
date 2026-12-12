package com.anipresence.data.correction

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * User correction for a detected title.
 *
 * [episode] overrides the parsed episode when non-null. Corrections are keyed
 * by (package, raw title) because notification titles are unstable across
 * episodes but stable for a given show in a given player.
 */
data class TitleCorrection(
    val packageName: String,
    val rawTitle: String,
    val correctedTitle: String,
    val episode: Int? = null,
    val updatedAtMs: Long = 0,
)

/** Pure JSON codec, kept separate from DataStore so it is JVM-testable. */
object CorrectionCodec {
    private val gson = Gson()
    private val listType = TypeToken.getParameterized(
        List::class.java,
        TitleCorrection::class.java,
    ).type

    fun encode(corrections: List<TitleCorrection>): String = gson.toJson(corrections)

    fun decode(raw: String?): List<TitleCorrection> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            gson.fromJson<List<TitleCorrection>>(raw, listType).orEmpty()
                .filter { it.packageName.isNotBlank() && it.correctedTitle.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

private val Context.correctionsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "title_corrections",
)

/** Persists manual title/episode corrections for detected media. */
class CorrectionStore(context: Context) {
    private val dataStore = context.applicationContext.correctionsDataStore

    val corrections: Flow<List<TitleCorrection>> = dataStore.data
        .catch { throwable ->
            if (throwable is IOException) {
                emit(emptyPreferences())
            } else {
                throw throwable
            }
        }
        .map { preferences -> CorrectionCodec.decode(preferences[KEY]) }

    suspend fun find(packageName: String, rawTitle: String): TitleCorrection? =
        corrections.first().firstOrNull {
            it.packageName == packageName && it.rawTitle == rawTitle
        }

    suspend fun save(correction: TitleCorrection) {
        dataStore.edit { preferences ->
            val current = CorrectionCodec.decode(preferences[KEY])
            val merged = current.filterNot {
                it.packageName == correction.packageName && it.rawTitle == correction.rawTitle
            } + correction
            preferences[KEY] = CorrectionCodec.encode(merged)
        }
    }

    suspend fun remove(packageName: String, rawTitle: String) {
        dataStore.edit { preferences ->
            val current = CorrectionCodec.decode(preferences[KEY])
            preferences[KEY] = CorrectionCodec.encode(
                current.filterNot {
                    it.packageName == packageName && it.rawTitle == rawTitle
                },
            )
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("corrections")
    }
}
