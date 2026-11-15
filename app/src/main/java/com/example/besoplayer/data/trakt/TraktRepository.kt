package com.example.besoplayer.data.trakt

import android.util.Log
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TraktRepository @Inject constructor(
    private val api: TraktApiService,
    private val auth: TraktAuthManager
) {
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
                    auth.saveTokens(it.accessToken, it.refreshToken)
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
        val token = auth.accessToken.first() ?: return null
        val clientId = auth.clientId.first() ?: return null
        
        // 1. Recherche par ID (Précision maximale)
        if (!tmdbId.isNullOrBlank() || !imdbId.isNullOrBlank()) {
            try {
                val idType = if (!imdbId.isNullOrBlank()) "imdb" else "tmdb"
                // Même règle que idType : un identifiant IMDb vide laisse la place à celui de TMDB
                val idValue = if (!imdbId.isNullOrBlank()) imdbId else tmdbId.orEmpty()
                Log.d("TraktRepository", "Searching by ID: $idType=$idValue (type=$type)")
                
                val results = api.searchById(idType, idValue, type, token = "Bearer $token", clientId = clientId)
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
            val results = api.search(type, query, token = "Bearer $token", clientId = clientId)
            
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
        val token = auth.accessToken.first() ?: return false
        val clientId = auth.clientId.first() ?: return false
        val request = TraktScrobbleRequest(movie = movie, show = show, episode = episode, progress = progress)
        return try {
            val resp = api.startScrobble(request, "Bearer $token", clientId)
            resp.isSuccessful
        } catch (e: Exception) { false }
    }

    suspend fun stopScrobble(movie: TraktMovie? = null, show: TraktShow? = null, episode: TraktEpisode? = null, progress: Float): Boolean {
        val token = auth.accessToken.first() ?: return false
        val clientId = auth.clientId.first() ?: return false
        val request = TraktScrobbleRequest(movie = movie, show = show, episode = episode, progress = progress)
        return try {
            val resp = api.stopScrobble(request, "Bearer $token", clientId)
            resp.isSuccessful
        } catch (e: Exception) { false }
    }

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
