package be.sebo.besoplayer.data.trakt

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import be.sebo.besoplayer.BuildConfig
import be.sebo.besoplayer.util.CleIntegree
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
    // Échéance de l'accès, en secondes depuis 1970 (24/11/2026) ; absente pour une connexion plus ancienne
    // ou reprise d'une sauvegarde : le premier refus de Trakt déclenche alors le renouvellement.
    private val EXPIRES_AT = longPreferencesKey("expires_at")

    val accessToken: Flow<String?> = context.traktDataStore.data.map { prefs ->
        prefs[ACCESS_TOKEN]
    }

    val refreshToken: Flow<String?> = context.traktDataStore.data.map { prefs ->
        prefs[REFRESH_TOKEN]
    }

    val echeance: Flow<Long?> = context.traktDataStore.data.map { prefs -> prefs[EXPIRES_AT] }

    val isLoggedIn: Flow<Boolean> = accessToken.map { it != null }

    suspend fun saveTokens(access: String, refresh: String, echeance: Long? = null) {
        context.traktDataStore.edit { prefs ->
            prefs[ACCESS_TOKEN] = access
            prefs[REFRESH_TOKEN] = refresh
            if (echeance != null) prefs[EXPIRES_AT] = echeance else prefs.remove(EXPIRES_AT)
        }
    }

    suspend fun clearTokens() {
        context.traktDataStore.edit { prefs ->
            prefs.remove(ACCESS_TOKEN)
            prefs.remove(REFRESH_TOKEN)
            prefs.remove(EXPIRES_AT)
        }
    }

    // Clé personnelle : identifiants d'une application Trakt saisis dans les réglages (facultatif).
    // Clé intégrée : celle de BesoPlayer, fournie à la construction (util/CleIntegree), jamais dans le code ni sur GitHub.
    // La clé personnelle passe avant ; sans elle, la clé intégrée sert, et chacun n'a plus qu'à se connecter.
    private val CLIENT_ID_KEY = stringPreferencesKey("trakt_client_id")
    private val CLIENT_SECRET_KEY = stringPreferencesKey("trakt_client_secret")

    private val cleIntegree: Pair<String, String>? by lazy {
        CleIntegree.trakt(BuildConfig.TRAKT_ID_BROUILLE, BuildConfig.TRAKT_SECRET_BROUILLE)
    }

    /** Vrai si cette version de BesoPlayer contient la clé Trakt intégrée. */
    val aCleIntegree: Boolean get() = cleIntegree != null

    private fun clePersonnelle(prefs: Preferences): Pair<String, String>? {
        val id = prefs[CLIENT_ID_KEY]?.takeIf { it.isNotBlank() } ?: return null
        val secret = prefs[CLIENT_SECRET_KEY]?.takeIf { it.isNotBlank() } ?: return null
        return id to secret
    }

    private fun cleActive(prefs: Preferences): Pair<String, String>? = clePersonnelle(prefs) ?: cleIntegree

    val clientId: Flow<String?> = context.traktDataStore.data.map { prefs -> cleActive(prefs)?.first }

    val clientSecret: Flow<String?> = context.traktDataStore.data.map { prefs -> cleActive(prefs)?.second }

    val hasClientCredentials: Flow<Boolean> = context.traktDataStore.data.map { prefs -> cleActive(prefs) != null }

    val hasCustomCredentials: Flow<Boolean> = context.traktDataStore.data.map { prefs -> clePersonnelle(prefs) != null }

    // Clé personnelle SEULEMENT : c'est elle seule qui part dans les sauvegardes et vers la télé,
    // jamais la clé intégrée (elle finirait en clair dans un fichier).
    val customClientId: Flow<String?> = context.traktDataStore.data.map { prefs -> clePersonnelle(prefs)?.first }

    val customClientSecret: Flow<String?> = context.traktDataStore.data.map { prefs -> clePersonnelle(prefs)?.second }

    suspend fun saveClientCredentials(id: String, secret: String) {
        context.traktDataStore.edit { prefs ->
            prefs[CLIENT_ID_KEY] = id.trim()
            prefs[CLIENT_SECRET_KEY] = secret.trim()
        }
    }

    // Supprimer la clé personnelle déconnecte aussi le compte : les jetons appartiennent à cette application Trakt.
    // La clé intégrée, elle, reste : BesoPlayer revient dessus.
    suspend fun clearClientCredentials() {
        context.traktDataStore.edit { prefs ->
            prefs.remove(CLIENT_ID_KEY)
            prefs.remove(CLIENT_SECRET_KEY)
            prefs.remove(ACCESS_TOKEN)
            prefs.remove(REFRESH_TOKEN)
            prefs.remove(EXPIRES_AT)
        }
    }

    fun getAuthUrl(clientId: String): String {
        return "https://trakt.tv/oauth/authorize?response_type=code&client_id=$clientId&redirect_uri=$REDIRECT_URI"
    }
}
