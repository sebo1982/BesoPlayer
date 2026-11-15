package com.example.besoplayer.data.tmdb

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.tmdbDataStore by preferencesDataStore(name = "tmdb_settings")

@Singleton
class TmdbSettingsManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")

    val apiKey: Flow<String?> = context.tmdbDataStore.data.map { prefs ->
        prefs[TMDB_API_KEY]
    }

    suspend fun saveApiKey(key: String) {
        context.tmdbDataStore.edit { prefs ->
            prefs[TMDB_API_KEY] = key
        }
    }

    suspend fun clearApiKey() {
        context.tmdbDataStore.edit { prefs ->
            prefs.remove(TMDB_API_KEY)
        }
    }
}
