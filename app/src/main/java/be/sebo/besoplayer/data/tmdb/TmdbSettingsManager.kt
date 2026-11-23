package be.sebo.besoplayer.data.tmdb

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import be.sebo.besoplayer.BuildConfig
import be.sebo.besoplayer.util.CleIntegree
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
    // Clé personnelle : saisie dans les réglages (facultatif), elle passe avant.
    // Clé intégrée : celle de BesoPlayer, fournie à la construction (util/CleIntegree), jamais dans le code ni sur GitHub.
    private val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")

    private val cleIntegree: String? by lazy { CleIntegree.tmdb(BuildConfig.TMDB_CLE_BROUILLEE) }

    /** Vrai si cette version de BesoPlayer contient la clé TheMovieDB intégrée. */
    val aCleIntegree: Boolean get() = cleIntegree != null

    /** Clé à utiliser pour les appels : la personnelle si elle existe, sinon l'intégrée. */
    val apiKey: Flow<String?> = context.tmdbDataStore.data.map { prefs ->
        prefs[TMDB_API_KEY]?.takeIf { it.isNotBlank() } ?: cleIntegree
    }

    // Clé personnelle SEULEMENT : c'est elle seule qui s'affiche et part dans les sauvegardes et vers la télé,
    // jamais la clé intégrée (elle finirait en clair dans un fichier).
    val customApiKey: Flow<String?> = context.tmdbDataStore.data.map { prefs ->
        prefs[TMDB_API_KEY]?.takeIf { it.isNotBlank() }
    }

    suspend fun saveApiKey(key: String) {
        context.tmdbDataStore.edit { prefs ->
            prefs[TMDB_API_KEY] = key
        }
    }

    // Supprime la clé personnelle ; la clé intégrée, elle, reste.
    suspend fun clearApiKey() {
        context.tmdbDataStore.edit { prefs ->
            prefs.remove(TMDB_API_KEY)
        }
    }
}
