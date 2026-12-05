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
    private val auth: TraktAuthManager,
    // Numéro TheMovieDB d'un titre qui n'en a pas (05/12/2026), pour le reconnaître chez Trakt
    private val tmdb: be.sebo.besoplayer.data.repository.TmdbRepository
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

    /** La recherche n'a pas pu se faire (réseau, Trakt en panne ou débordé) : à réessayer plus tard, pas « introuvable ». */
    class RechercheImpossible : Exception("Trakt injoignable pour la recherche")

    /**
     * Les numéros Trakt d'un film ([type] « movie ») ou d'une série (« show ») pour l'historique (02/12/2026),
     * ou null s'il est introuvable. Lève RechercheImpossible quand Trakt n'a pas pu répondre : le « vu » attend.
     */
    suspend fun trouverPourHistorique(type: String, titre: String, annee: Int?, tmdb: Int?, imdb: String?): TraktIds? {
        val r = rechercher(titre, annee, type, tmdb?.toString(), imdb, strict = true)
        return if (type == "movie") r?.movie?.ids else r?.show?.ids
    }

    suspend fun findItem(title: String, year: Int? = null, type: String = "movie", tmdbId: String? = null, imdbId: String? = null): TraktSearchResponse? =
        rechercher(title, year, type, tmdbId, imdbId, strict = false)

    /** Panne passagère (réseau, trop de demandes, serveur de Trakt) plutôt que réponse « rien trouvé ». */
    private fun estPanne(e: Exception): Boolean =
        e is java.io.IOException || (e is retrofit2.HttpException && (e.code() == 429 || e.code() >= 500))

    private suspend fun rechercher(title: String, year: Int?, type: String, tmdbId: String?, imdbId: String?, strict: Boolean): TraktSearchResponse? {
        var panne = false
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("TraktRepository", "ID search error", e)
                if (estPanne(e)) {
                    panne = true
                    // Même réseau pour la recherche par le titre : inutile d'insister, on réessaiera
                    if (strict) throw RechercheImpossible()
                }
            }
        }

        // 1 bis. Sans aucun numéro : celui de TheMovieDB, par le nom exact (05/12/2026). Trakt range beaucoup d'œuvres
        // sous leur titre anglais (« La casa de papel » = « Money Heist ») : la recherche par le texte ci-dessous les
        // refuse, ou propose une autre œuvre en premier (« Money Heist: From Tokyo to Berlin », mesuré ce jour-là).
        if (tmdbId.isNullOrBlank() && imdbId.isNullOrBlank() && title.isNotBlank()) {
            val requete = be.sebo.besoplayer.util.RechercheTmdb.requete(title)
                .let { if (it.annee == null && year != null) it.copy(annee = year) else it }
            val numero = tmdb.numeroExact(requete, serie = type == "show")
            if (numero.isFailure) panne = true
            val n = numero.getOrNull()
            if (n != null) {
                try {
                    val match = api.searchById("tmdb", n.toString(), type, clientId = clientId).find {
                        (type == "movie" && it.movie != null) || (type == "show" && it.show != null)
                    }
                    if (match != null) {
                        Log.w("TraktRepository", "Trakt : « ${requete.texte} » reconnu par son numéro TheMovieDB ($n)")
                        return match
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("TraktRepository", "TMDB number search error", e)
                    if (estPanne(e)) {
                        panne = true
                        if (strict) throw RechercheImpossible()
                    }
                }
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("TraktRepository", "Text search error", e)
            if (estPanne(e)) panne = true
        }
        if (strict && panne) throw RechercheImpossible()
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

    // --- Historique (02/12/2026) : appels du compte, réponse brute ou null si l'appel n'a pas pu partir ---

    /** Vrai si un compte Trakt est relié sur cet appareil. */
    suspend fun estConnecte(): Boolean = auth.accessToken.first() != null

    suspend fun ajouterHistorique(demande: TraktHistoriqueDemande): Response<TraktHistoriqueReponse>? =
        avecAccesReponse { acces, clientId -> api.addToHistory(demande, "Bearer $acces", clientId) }

    suspend fun historiqueFilm(traktId: Int): Response<List<TraktHistoriqueLigne>>? =
        avecAccesReponse { acces, clientId -> api.movieHistory(traktId, token = "Bearer $acces", clientId = clientId) }

    suspend fun avancementSerie(traktId: Int): Response<TraktAvancementSerie>? =
        avecAccesReponse { acces, clientId -> api.showWatchedProgress(traktId, token = "Bearer $acces", clientId = clientId) }

    /** Message pour l'écran (même chemin que « connexion expirée »). */
    fun annoncer(message: String) {
        _messages.tryEmit(message)
    }

    /**
     * Appel qui touche au compte (24/11/2026) : accès renouvelé avant son échéance ; si Trakt le refuse quand même
     * (401 : connexion d'avant ce jour, sans échéance connue), un renouvellement puis un seul nouvel essai.
     */
    private suspend fun avecAcces(appel: suspend (acces: String, clientId: String) -> Response<Void>): Boolean =
        avecAccesReponse(appel)?.isSuccessful == true

    /**
     * Même règle qu'avecAcces, mais rend la réponse de Trakt (02/12/2026), ou null si l'appel n'a pas pu partir :
     * pas de compte relié, pas de clé, réseau. Un 401 qui reste après le renouvellement est rendu tel quel.
     */
    private suspend fun <T> avecAccesReponse(appel: suspend (acces: String, clientId: String) -> Response<T>): Response<T>? {
        val clientId = auth.clientId.first() ?: return null
        val acces = accesValable() ?: return null
        return try {
            val resp = appel(acces, clientId)
            if (resp.code() == 401) {
                Log.w("TraktRepository", "Trakt : accès refusé (401), renouvellement")
                val nouveau = renouveler(acces) ?: return resp
                appel(nouveau, clientId)
            } else {
                resp
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TraktRepository", "Trakt : appel impossible pour l'instant (${e.javaClass.simpleName})")
            null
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
