package be.sebo.besoplayer.data.trakt

import android.util.Log
import be.sebo.besoplayer.util.AccesTrakt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TraktRepository @Inject constructor(
    private val api: TraktApiService,
    private val auth: TraktAuthManager
) {
    // Le code de renouvellement ne sert qu'une fois : deux renouvellements en même temps déconnecteraient le compte.
    private val verrouRenouvellement = Mutex()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Messages pour l'écran : connexion Trakt perdue, à refaire (24/11/2026). */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Enregistre une connexion obtenue par code QR, par code ou par renouvellement, avec son échéance. */
    suspend fun enregistrerConnexion(reponse: TraktTokenResponse) {
        val echeance = AccesTrakt.echeance(reponse.createdAt, reponse.expiresIn, maintenant())
        auth.saveTokens(reponse.accessToken, reponse.refreshToken, echeance)
    }
    suspend fun authenticate(code: String): Boolean {
        val clientId = auth.clientId.first() ?: return false
        val clientSecret = auth.clientSecret.first() ?: return false
        try {
            val body = mapOf(
                "code" to code,
                "client_id" to clientId,
                "client_secret" to clientSecret,
                "redirect_uri" to TraktAuthManager.REDIRECT_URI,
                "grant_type" to "authorization_code"
            )
            val resp = api.getToken(body)
            if (resp.isSuccessful) {
                resp.body()?.let {
                    enregistrerConnexion(it)
                    return true
                }
            }
        } catch (e: Exception) {
            Log.e("TraktRepository", "Auth error", e)
        }
        return false
    }

    suspend fun getDeviceCode(): TraktDeviceCodeResponse? {
        val clientId = auth.clientId.first() ?: return null
        return try {
            val body = mapOf("client_id" to clientId)
            val resp = api.getDeviceCode(body)
            if (resp.isSuccessful) {
                val bodyRes = resp.body()
                Log.d("TraktRepository", "Device code success: ${bodyRes?.verificationUrl} - ${bodyRes?.userCode}")
                bodyRes
            } else {
                Log.e("TraktRepository", "Device code error: ${resp.code()} - ${resp.errorBody()?.string()}")
                null
            }
        } catch (e: Exception) {
            Log.e("TraktRepository", "Device code exception", e)
            null
        }
    }

    suspend fun getDeviceToken(deviceCode: String): TraktTokenResponse? {
        val clientId = auth.clientId.first() ?: return null
        val clientSecret = auth.clientSecret.first() ?: return null
        return try {
            val body = mapOf(
                "code" to deviceCode,
                "client_id" to clientId,
                "client_secret" to clientSecret
            )
            val resp = api.getDeviceToken(body)
            if (resp.isSuccessful) resp.body() else null
        } catch (e: Exception) {
            null
        }
    }

    suspend fun findItem(title: String, year: Int? = null, type: String = "movie", tmdbId: String? = null, imdbId: String? = null): TraktSearchResponse? {
        if (title.isBlank() && tmdbId.isNullOrBlank() && imdbId.isNullOrBlank()) return null
        // Sans compte connecté, rien à signaler : inutile de chercher. Mais la recherche elle-même part avec la
        // seule clé de l'appli (24/11/2026) : avec l'accès du compte, un accès périmé la faisait refuser (401).
        auth.accessToken.first() ?: return null
        val clientId = auth.clientId.first() ?: return null
        
        // 1. Recherche par ID (Précision maximale)
        if (!tmdbId.isNullOrBlank() || !imdbId.isNullOrBlank()) {
            try {
                val idType = if (!imdbId.isNullOrBlank()) "imdb" else "tmdb"
                // Même règle que idType : un identifiant IMDb vide laisse la place à celui de TMDB
                val idValue = if (!imdbId.isNullOrBlank()) imdbId else tmdbId.orEmpty()
                Log.d("TraktRepository", "Searching by ID: $idType=$idValue (type=$type)")
                
                val results = api.searchById(idType, idValue, type, clientId = clientId)
                if (results.isNotEmpty()) {
                    val match = results.find { 
                        (type == "movie" && it.movie != null) || (type == "show" && it.show != null) 
                    }
                    if (match != null) return match
                }
            } catch (e: Exception) {
                Log.e("TraktRepository", "ID search error", e)
            }
        }

        // 2. Recherche par texte (Fallback)
        try {
            val query = if (year != null) "$title $year" else title
            Log.d("TraktRepository", "Searching text: '$query' (type=$type)")
            val results = api.search(type, query, clientId = clientId)
            
            val scoredResults = results.mapNotNull { res ->
                // On donne la priorité au type demandé
                val resultTitle = when (type) {
                    "movie" -> res.movie?.title
                    "show" -> res.show?.title
                    else -> res.movie?.title ?: res.show?.title
                } ?: return@mapNotNull null

                val resultYear = res.movie?.year ?: res.show?.year
                var score = calculateSimilarity(title.lowercase(), resultTitle.lowercase())
                
                // Bonus si l'année correspond exactement
                if (year != null && resultYear != null && year == resultYear) score += 0.3f
                
                // Bonus si c'est exactement le type attendu
                val isCorrectType = if (type == "movie") res.movie != null else res.show != null
                if (isCorrectType) score += 0.1f

                res to score
            }.sortedByDescending { it.second }

            val bestMatch = scoredResults.firstOrNull()
            if (bestMatch != null && bestMatch.second > 0.4f) {
                Log.d("TraktRepository", "Text match found: ${bestMatch.first.movie?.title ?: bestMatch.first.show?.title}")
                return bestMatch.first
            }
        } catch (e: Exception) {
            Log.e("TraktRepository", "Text search error", e)
        }
        return null
    }

    suspend fun startScrobble(movie: TraktMovie? = null, show: TraktShow? = null, episode: TraktEpisode? = null, progress: Float): Boolean {
        val request = TraktScrobbleRequest(movie = movie, show = show, episode = episode, progress = progress)
        return avecAcces { acces, clientId -> api.startScrobble(request, "Bearer $acces", clientId) }
    }

    suspend fun stopScrobble(movie: TraktMovie? = null, show: TraktShow? = null, episode: TraktEpisode? = null, progress: Float): Boolean {
        val request = TraktScrobbleRequest(movie = movie, show = show, episode = episode, progress = progress)
        return avecAcces { acces, clientId -> api.stopScrobble(request, "Bearer $acces", clientId) }
    }

    /**
     * Appel qui touche au compte (24/11/2026) : accès renouvelé avant son échéance ; si Trakt le refuse quand même
     * (401 : connexion d'avant ce jour, sans échéance connue), un renouvellement puis un seul nouvel essai.
     */
    private suspend fun avecAcces(appel: suspend (acces: String, clientId: String) -> Response<Void>): Boolean {
        val clientId = auth.clientId.first() ?: return false
        val acces = accesValable() ?: return false
        return try {
            val resp = appel(acces, clientId)
            if (resp.code() == 401) {
                Log.w("TraktRepository", "Trakt : accès refusé (401), renouvellement")
                val nouveau = renouveler(acces) ?: return false
                appel(nouveau, clientId).isSuccessful
            } else {
                resp.isSuccessful
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun accesValable(): String? {
        val acces = auth.accessToken.first() ?: return null
        if (!AccesTrakt.aRenouveler(auth.echeance.first(), maintenant())) return acces
        // Renouvellement remis à plus tard (réseau, Trakt indisponible) : l'accès actuel sert encore.
        return renouveler(acces) ?: auth.accessToken.first()
    }

    /**
     * Renouvelle l'accès [accesUse] avec le code de renouvellement. Rend le nouvel accès, ou null.
     * Si un autre appel l'a déjà renouvelé pendant l'attente du verrou, rend celui-là sans redemander.
     */
    private suspend fun renouveler(accesUse: String): String? = verrouRenouvellement.withLock {
        val actuel = auth.accessToken.first() ?: return@withLock null
        if (actuel != accesUse) return@withLock actuel
        val code = auth.refreshToken.first()
        val clientId = auth.clientId.first()
        val clientSecret = auth.clientSecret.first()
        if (code.isNullOrBlank() || clientId == null || clientSecret == null) {
            connexionPerdue("pas de code de renouvellement")
            return@withLock null
        }
        try {
            val resp = api.getToken(
                mapOf(
                    "refresh_token" to code,
                    "client_id" to clientId,
                    "client_secret" to clientSecret,
                    "redirect_uri" to TraktAuthManager.REDIRECT_URI,
                    "grant_type" to "refresh_token"
                )
            )
            when (AccesTrakt.issue(resp.code())) {
                AccesTrakt.Issue.RENOUVELE -> {
                    val reponse = resp.body()
                    if (reponse == null) {
                        Log.w("TraktRepository", "Trakt : renouvellement sans réponse lisible")
                        null
                    } else {
                        enregistrerConnexion(reponse)
                        Log.w("TraktRepository", "Trakt : accès renouvelé (${reponse.expiresIn / 86400} j)")
                        reponse.accessToken
                    }
                }
                AccesTrakt.Issue.PERDU -> {
                    connexionPerdue("renouvellement refusé, HTTP ${resp.code()}")
                    null
                }
                AccesTrakt.Issue.PLUS_TARD -> {
                    Log.w("TraktRepository", "Trakt : renouvellement remis à plus tard, HTTP ${resp.code()}")
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TraktRepository", "Trakt : renouvellement impossible pour l'instant", e)
            null
        }
    }

    /** Connexion morte : on l'efface (les réglages proposent de nouveau le code QR) et on le dit. */
    private suspend fun connexionPerdue(raison: String) {
        Log.w("TraktRepository", "Trakt : connexion perdue ($raison), reconnexion nécessaire")
        auth.clearTokens()
        _messages.tryEmit("Trakt.tv : connexion expirée. Reconnectez-vous dans Options avancées > Comptes externes")
    }

    private fun maintenant(): Long = System.currentTimeMillis() / 1000

    private fun calculateSimilarity(s1: String, s2: String): Float {
        val norm1 = s1.lowercase().removeAccents()
        val norm2 = s2.lowercase().removeAccents()
        val words1 = norm1.split(Regex("\\W+")).filter { it.length > 2 }.toSet()
        val words2 = norm2.split(Regex("\\W+")).filter { it.length > 2 }.toSet()
        if (words1.isEmpty() || words2.isEmpty()) return 0f
        val intersection = words1.intersect(words2).size
        val score = intersection.toFloat() / words1.size.coerceAtMost(words2.size).toFloat()
        return if (norm1.contains(norm2) || norm2.contains(norm1)) score + 0.2f else score
    }

    private fun String.removeAccents(): String {
        val temp = java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFD)
        return Regex("\\p{InCombiningDiacriticalMarks}+").replace(temp, "")
    }
}
