package be.sebo.besoplayer.data.repository

import android.util.Log
import be.sebo.besoplayer.data.model.TmdbItem
import be.sebo.besoplayer.data.remote.TmdbApiService
import be.sebo.besoplayer.data.tmdb.TmdbSettingsManager
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TmdbRepository @Inject constructor(
    private val tmdbApiService: TmdbApiService,
    private val tmdbSettings: TmdbSettingsManager
) {
    suspend fun getTrendingMovies(): Result<List<TmdbItem>> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            Log.d("TmdbRepository", "Fetching trending movies...")
            val response = tmdbApiService.getTrendingMovies(key)
            Log.d("TmdbRepository", "Trending movies success: ${response.results.size} items")
            Result.success(response.results)
        } catch (e: Exception) {
            Log.e("TmdbRepository", "Trending movies error", e)
            Result.failure(e)
        }
    }

    suspend fun getTrendingSeries(): Result<List<TmdbItem>> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            Log.d("TmdbRepository", "Fetching trending series...")
            val response = tmdbApiService.getTrendingSeries(key)
            Log.d("TmdbRepository", "Trending series success: ${response.results.size} items")
            Result.success(response.results)
        } catch (e: Exception) {
            Log.e("TmdbRepository", "Trending series error", e)
            Result.failure(e)
        }
    }

    suspend fun searchMedia(query: String): Result<TmdbItem?> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            val response = tmdbApiService.searchMulti(key, query)
            Result.success(response.results.firstOrNull())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Recherche d'une vidéo du téléphone. N'envoie que le titre et l'année tirés du nom du fichier,
     * et rien du tout pour une vidéo personnelle. Ne renvoie un résultat que s'il correspond vraiment.
     */
    suspend fun searchLocalMedia(parsed: be.sebo.besoplayer.util.LocalMediaTitle.Parsed): Result<TmdbItem?> {
        if (!parsed.canSearchOnline) return Result.success(null)
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            suspend fun search(year: Int?): List<TmdbItem> =
                if (parsed.isEpisode) tmdbApiService.searchTv(key, parsed.title, year).results
                else tmdbApiService.searchMovie(key, parsed.title, year).results

            var best = be.sebo.besoplayer.util.LocalMediaTitle.pickBest(parsed, search(parsed.year))
            // Une sortie datée d'une autre année selon les pays : nouvel essai sans l'année, toujours vérifié
            if (best == null && parsed.year != null) {
                best = be.sebo.besoplayer.util.LocalMediaTitle.pickBest(parsed, search(null))
            }
            Result.success(best)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun findMediaByImdbId(imdbId: String): Result<be.sebo.besoplayer.data.model.TmdbItem?> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            val response = tmdbApiService.findByExternalId(imdbId, key)
            val result = response.movieResults.firstOrNull() ?: response.tvResults.firstOrNull()
            Result.success(result)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getMovieDetails(movieId: String): Result<be.sebo.besoplayer.data.model.TmdbItem> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            Result.success(tmdbApiService.getMovieDetails(movieId, key))
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun getTvDetails(tvId: String): Result<be.sebo.besoplayer.data.model.TmdbItem> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            Result.success(tmdbApiService.getTvDetails(tvId, key))
        } catch (e: Exception) { Result.failure(e) }
    }
}
