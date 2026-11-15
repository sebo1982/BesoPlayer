package com.example.besoplayer.data.repository

import android.util.Log
import com.example.besoplayer.data.local.PlaylistItemDao
import com.example.besoplayer.data.model.PlaylistItem
import com.example.besoplayer.data.model.PlaylistItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaylistSearchRepository @Inject constructor(
    private val playlistItemDao: PlaylistItemDao
) {
    companion object {
        private const val TAG = "PlaylistSearchRepository"
    }

    suspend fun indexItems(accountId: Long, categoryType: String, items: List<PlaylistItem>) {
        withContext(Dispatchers.IO) {
            try {
                playlistItemDao.clearByAccountAndType(accountId, categoryType)
                if (items.isNotEmpty()) {
                    val entities = items.map { PlaylistItemEntity.fromPlaylistItem(it, categoryType) }
                    entities.chunked(1000).forEach { chunk ->
                        playlistItemDao.insertAllWithFts(chunk)
                    }
                    Log.d(TAG, "Indexed ${items.size} items in Room FTS for account $accountId ($categoryType)")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error indexing items in Room FTS", e)
            }
        }
    }

    suspend fun search(
        query: String,
        accountId: Long? = null,
        categoryType: String? = null,
        limit: Int = 500
    ): List<PlaylistItem> {
        return withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isBlank()) return@withContext emptyList()

            try {
                // 1. Essayer la recherche rapide FTS (Prefix matching)
                val ftsQuery = formatFtsQuery(trimmed)
                val ftsEntities = if (ftsQuery.isNotBlank()) {
                    playlistItemDao.searchFts(ftsQuery, accountId, categoryType, limit)
                } else emptyList()

                if (ftsEntities.isNotEmpty()) {
                    // Évaluer et trier par score de pertinence fuzzy
                    return@withContext ftsEntities.map { entity ->
                        val score = com.example.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, entity.title, entity.groupName)
                        Pair(entity.toPlaylistItem(), if (score > 0) score else 50)
                    }.sortedByDescending { it.second }
                    .map { it.first }
                }

                // 2. Recherche par LIKE (Fallback)
                val likeEntities = playlistItemDao.searchLike(trimmed, accountId, categoryType, limit)
                if (likeEntities.isNotEmpty()) {
                    return@withContext likeEntities.map { entity ->
                        val score = com.example.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, entity.title, entity.groupName)
                        Pair(entity.toPlaylistItem(), if (score > 0) score else 40)
                    }.sortedByDescending { it.second }
                    .map { it.first }
                }

                // 3. Recherche Fuzzy complète avec tolérance aux fautes de frappe (Levenshtein)
                val candidates = playlistItemDao.getAllCandidates(accountId, categoryType, limit = 3000)
                candidates.asSequence()
                    .map { entity ->
                        val score = com.example.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, entity.title, entity.groupName)
                        Pair(entity.toPlaylistItem(), score)
                    }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .take(limit)
                    .map { it.first }
                    .toList()

            } catch (e: Exception) {
                Log.e(TAG, "Search error, falling back to basic search", e)
                emptyList()
            }
        }
    }

    suspend fun clearAccount(accountId: Long) {
        withContext(Dispatchers.IO) {
            try {
                playlistItemDao.deleteByAccount(accountId)
            } catch (e: Exception) {
                Log.e(TAG, "Error clearing account FTS data", e)
            }
        }
    }

    suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            try {
                playlistItemDao.clearAll()
            } catch (e: Exception) {
                Log.e(TAG, "Error clearing all FTS data", e)
            }
        }
    }

    private fun formatFtsQuery(query: String): String {
        val clean = query.replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").trim()
        val tokens = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" ") { "$it*" }
    }
}
