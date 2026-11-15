package com.example.besoplayer.data.repository

import android.util.Log
import com.example.besoplayer.data.model.TmdbItem
import com.example.besoplayer.data.remote.TmdbApiService
import com.example.besoplayer.data.tmdb.TmdbSettingsManager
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

    suspend fun findMediaByImdbId(imdbId: String): Result<com.example.besoplayer.data.model.TmdbItem?> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            val response = tmdbApiService.findByExternalId(imdbId, key)
            val result = response.movieResults.firstOrNull() ?: response.tvResults.firstOrNull()
            Result.success(result)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getMovieDetails(movieId: String): Result<com.example.besoplayer.data.model.TmdbItem> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            Result.success(tmdbApiService.getMovieDetails(movieId, key))
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun getTvDetails(tvId: String): Result<com.example.besoplayer.data.model.TmdbItem> {
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            Result.success(tmdbApiService.getTvDetails(tvId, key))
        } catch (e: Exception) { Result.failure(e) }
    }
}
