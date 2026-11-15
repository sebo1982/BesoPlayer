package com.example.besoplayer.data.trakt

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.traktDataStore by preferencesDataStore(name = "trakt_auth")

@Singleton
class TraktAuthManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val REDIRECT_URI = "urn:ietf:wg:oauth:2.0:oob"
    }

    private val ACCESS_TOKEN = stringPreferencesKey("access_token")
    private val REFRESH_TOKEN = stringPreferencesKey("refresh_token")

    val accessToken: Flow<String?> = context.traktDataStore.data.map { prefs ->
        prefs[ACCESS_TOKEN]
    }

    val refreshToken: Flow<String?> = context.traktDataStore.data.map { prefs ->
        prefs[REFRESH_TOKEN]
    }

    val isLoggedIn: Flow<Boolean> = accessToken.map { it != null }

    suspend fun saveTokens(access: String, refresh: String) {
        context.traktDataStore.edit { prefs ->
            prefs[ACCESS_TOKEN] = access
            prefs[REFRESH_TOKEN] = refresh
        }
    }

    suspend fun clearTokens() {
        context.traktDataStore.edit { prefs ->
            prefs.remove(ACCESS_TOKEN)
            prefs.remove(REFRESH_TOKEN)
        }
    }

    // Identifiants de l'application Trakt de l'utilisateur, saisis dans les réglages
    // (jamais écrits dans le code ni sur GitHub).
    private val CLIENT_ID_KEY = stringPreferencesKey("trakt_client_id")
    private val CLIENT_SECRET_KEY = stringPreferencesKey("trakt_client_secret")

    val clientId: Flow<String?> = context.traktDataStore.data.map { prefs ->
        prefs[CLIENT_ID_KEY]?.takeIf { it.isNotBlank() }
    }

    val clientSecret: Flow<String?> = context.traktDataStore.data.map { prefs ->
        prefs[CLIENT_SECRET_KEY]?.takeIf { it.isNotBlank() }
    }

    val hasClientCredentials: Flow<Boolean> = context.traktDataStore.data.map { prefs ->
        !prefs[CLIENT_ID_KEY].isNullOrBlank() && !prefs[CLIENT_SECRET_KEY].isNullOrBlank()
    }

    suspend fun saveClientCredentials(id: String, secret: String) {
        context.traktDataStore.edit { prefs ->
            prefs[CLIENT_ID_KEY] = id.trim()
            prefs[CLIENT_SECRET_KEY] = secret.trim()
        }
    }

    // Supprimer la clé déconnecte aussi le compte : les jetons appartiennent à cette application Trakt.
    suspend fun clearClientCredentials() {
        context.traktDataStore.edit { prefs ->
            prefs.remove(CLIENT_ID_KEY)
            prefs.remove(CLIENT_SECRET_KEY)
            prefs.remove(ACCESS_TOKEN)
            prefs.remove(REFRESH_TOKEN)
        }
    }

    fun getAuthUrl(clientId: String): String {
        return "https://trakt.tv/oauth/authorize?response_type=code&client_id=$clientId&redirect_uri=$REDIRECT_URI"
    }
}
