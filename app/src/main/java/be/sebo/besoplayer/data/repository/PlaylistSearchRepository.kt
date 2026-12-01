package be.sebo.besoplayer.data.repository

import android.util.Log
import be.sebo.besoplayer.data.local.PlaylistItemDao
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.PlaylistItemEntity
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
                        val score = be.sebo.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, entity.title, entity.groupName)
                        Pair(entity.toPlaylistItem(), if (score > 0) score else 50)
                    }.sortedByDescending { it.second }
                    .map { it.first }
                }

                // 2. Recherche par LIKE (Fallback)
                val likeEntities = playlistItemDao.searchLike(trimmed, accountId, categoryType, limit)
                if (likeEntities.isNotEmpty()) {
                    return@withContext likeEntities.map { entity ->
                        val score = be.sebo.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, entity.title, entity.groupName)
                        Pair(entity.toPlaylistItem(), if (score > 0) score else 40)
                    }.sortedByDescending { it.second }
                    .map { it.first }
                }

                // 3. Recherche Fuzzy complète avec tolérance aux fautes de frappe (Levenshtein)
                val candidates = playlistItemDao.getAllCandidates(accountId, categoryType, limit = 3000)
                candidates.asSequence()
                    .map { entity ->
                        val score = be.sebo.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, entity.title, entity.groupName)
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

    /**
     * Recherche par le titre dans l'index de PLUSIEURS comptes (29/11/2026, util/RechercheComptes) : tous les comptes
     * actifs, sans charger leurs listes en mémoire. Même ordre que [search] : plein texte, puis contient, puis
     * tolérance aux fautes sur un échantillon borné. [garder] reçoit le type d'index de chaque ligne (les listes M3U
     * mêlent chaînes, films et séries) et le titre ; il trie ce qui a sa place dans la section.
     */
    suspend fun rechercherDansComptes(
        query: String,
        accountIds: List<Long>,
        categoryTypes: List<String>,
        limit: Int = 500,
        garder: (String, PlaylistItem) -> Boolean = { _, _ -> true }
    ): List<PlaylistItem> {
        val trimmed = query.trim()
        if (trimmed.isBlank() || accountIds.isEmpty() || categoryTypes.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            fun noter(entites: List<PlaylistItemEntity>, minimum: Int, garderSansScore: Boolean): List<PlaylistItem> =
                entites.asSequence()
                    .map { e -> e to e.toPlaylistItem() }
                    .filter { (e, item) -> garder(e.categoryType, item) }
                    .map { (e, item) ->
                        val score = be.sebo.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, e.title, e.groupName)
                        item to (if (score > 0) score else if (garderSansScore) minimum else 0)
                    }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .map { it.first }
                    .take(limit)
                    .toList()
            try {
                val ftsQuery = formatFtsQuery(trimmed)
                if (ftsQuery.isNotBlank()) {
                    val fts = noter(playlistItemDao.searchFtsComptes(ftsQuery, accountIds, categoryTypes, limit), 50, true)
                    if (fts.isNotEmpty()) return@withContext fts
                }
                val like = noter(playlistItemDao.searchLikeComptes(trimmed, accountIds, categoryTypes, limit), 40, true)
                if (like.isNotEmpty()) return@withContext like
                noter(playlistItemDao.getCandidatesComptes(accountIds, categoryTypes, 3000), 0, false)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Erreur de recherche sur plusieurs comptes", e)
                emptyList()
            }
        }
    }

    /**
     * Titres de l'index qui portent l'un des [tmdbIds] (numéros TheMovieDB, déjà mis sous leurs deux formes par
     * util/RechercheComptes.numerosPourIndex), dans plusieurs comptes. Rangés dans l'ordre des numéros : la 1re œuvre
     * trouvée par TheMovieDB d'abord.
     */
    suspend fun parNumerosTmdb(
        tmdbIds: List<String>,
        accountIds: List<Long>,
        categoryTypes: List<String>,
        limit: Int = 300,
        garder: (String, PlaylistItem) -> Boolean = { _, _ -> true }
    ): List<PlaylistItem> {
        if (tmdbIds.isEmpty() || accountIds.isEmpty() || categoryTypes.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                val rang = tmdbIds.withIndex().associate { (i, n) -> n.removeSuffix(".0") to i }
                playlistItemDao.parNumerosTmdb(tmdbIds, accountIds, categoryTypes, limit)
                    .asSequence()
                    .map { e -> e to e.toPlaylistItem() }
                    .filter { (e, item) -> garder(e.categoryType, item) }
                    .sortedBy { (e, _) -> rang[e.tmdbId.orEmpty().trim().removeSuffix(".0")] ?: Int.MAX_VALUE }
                    .map { it.second }
                    .toList()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Erreur de recherche par numéro TheMovieDB", e)
                emptyList()
            }
        }
    }

    /** Nombre de lignes de l'index pour un compte et un type (liste M3U inchangée : pas de réenregistrement). */
    suspend fun nombreIndexes(accountId: Long, categoryType: String): Int = withContext(Dispatchers.IO) {
        try { playlistItemDao.countByAccountAndType(accountId, categoryType) } catch (e: Exception) { -1 }
    }

    /** Comptage de l'index par compte et par type, avec la part des titres qui ont un numéro TheMovieDB. */
    suspend fun comptageNumeros(): List<be.sebo.besoplayer.data.local.ComptageIndex> = withContext(Dispatchers.IO) {
        try { playlistItemDao.comptageNumeros() } catch (e: Exception) { emptyList() }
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
