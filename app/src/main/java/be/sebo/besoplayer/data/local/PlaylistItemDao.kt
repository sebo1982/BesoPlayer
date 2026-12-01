package be.sebo.besoplayer.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import be.sebo.besoplayer.data.model.PlaylistItemEntity
import be.sebo.besoplayer.data.model.PlaylistItemFtsEntity

@Dao
interface PlaylistItemDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<PlaylistItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFtsItems(items: List<PlaylistItemFtsEntity>)

    @Transaction
    suspend fun insertAllWithFts(items: List<PlaylistItemEntity>) {
        insertItems(items)
        val ftsList = items.map {
            PlaylistItemFtsEntity(
                itemId = it.id,
                title = it.title,
                groupName = it.groupName
            )
        }
        insertFtsItems(ftsList)
    }

    @Query("DELETE FROM playlist_items WHERE accountId = :accountId AND categoryType = :categoryType")
    suspend fun deleteByAccountAndType(accountId: Long, categoryType: String)

    @Query("DELETE FROM playlist_items_fts WHERE itemId IN (SELECT id FROM playlist_items WHERE accountId = :accountId AND categoryType = :categoryType)")
    suspend fun deleteFtsByAccountAndType(accountId: Long, categoryType: String)

    @Transaction
    suspend fun clearByAccountAndType(accountId: Long, categoryType: String) {
        deleteFtsByAccountAndType(accountId, categoryType)
        deleteByAccountAndType(accountId, categoryType)
    }

    @Query("DELETE FROM playlist_items WHERE accountId = :accountId")
    suspend fun deleteByAccount(accountId: Long)

    @Query("DELETE FROM playlist_items_fts")
    suspend fun clearAllFts()

    @Query("DELETE FROM playlist_items")
    suspend fun clearAllItems()

    @Transaction
    suspend fun clearAll() {
        clearAllFts()
        clearAllItems()
    }

    @Query("SELECT COUNT(*) FROM playlist_items")
    suspend fun getItemCount(): Int

    // FTS Full-Text Search
    @Query("""
        SELECT p.* FROM playlist_items p
        JOIN playlist_items_fts fts ON p.id = fts.itemId
        WHERE playlist_items_fts MATCH :ftsQuery
        AND (:accountId IS NULL OR p.accountId = :accountId)
        AND (:categoryType IS NULL OR p.categoryType = :categoryType)
        LIMIT :limit
    """)
    suspend fun searchFts(
        ftsQuery: String,
        accountId: Long? = null,
        categoryType: String? = null,
        limit: Int = 500
    ): List<PlaylistItemEntity>

    // Fallback LIKE search
    @Query("""
        SELECT * FROM playlist_items
        WHERE (title LIKE '%' || :query || '%' OR groupName LIKE '%' || :query || '%')
        AND (:accountId IS NULL OR accountId = :accountId)
        AND (:categoryType IS NULL OR categoryType = :categoryType)
        LIMIT :limit
    """)
    suspend fun searchLike(
        query: String,
        accountId: Long? = null,
        categoryType: String? = null,
        limit: Int = 500
    ): List<PlaylistItemEntity>

    // Récupération de candidats pour le Fuzzy Matching (Tolérance aux fautes)
    @Query("""
        SELECT * FROM playlist_items
        WHERE (:accountId IS NULL OR accountId = :accountId)
        AND (:categoryType IS NULL OR categoryType = :categoryType)
        LIMIT :limit
    """)
    suspend fun getAllCandidates(
        accountId: Long? = null,
        categoryType: String? = null,
        limit: Int = 3000
    ): List<PlaylistItemEntity>

    // --- Recherche sur plusieurs comptes à la fois (29/11/2026, util/RechercheComptes) : tous les comptes actifs,
    // sans charger leurs listes en mémoire. Listes jamais vides (l'appelant s'arrête avant).

    @Query("""
        SELECT p.* FROM playlist_items p
        JOIN playlist_items_fts fts ON p.id = fts.itemId
        WHERE playlist_items_fts MATCH :ftsQuery
        AND p.accountId IN (:accountIds)
        AND p.categoryType IN (:categoryTypes)
        LIMIT :limit
    """)
    suspend fun searchFtsComptes(
        ftsQuery: String,
        accountIds: List<Long>,
        categoryTypes: List<String>,
        limit: Int = 500
    ): List<PlaylistItemEntity>

    @Query("""
        SELECT * FROM playlist_items
        WHERE (title LIKE '%' || :query || '%' OR groupName LIKE '%' || :query || '%')
        AND accountId IN (:accountIds)
        AND categoryType IN (:categoryTypes)
        LIMIT :limit
    """)
    suspend fun searchLikeComptes(
        query: String,
        accountIds: List<Long>,
        categoryTypes: List<String>,
        limit: Int = 500
    ): List<PlaylistItemEntity>

    @Query("""
        SELECT * FROM playlist_items
        WHERE accountId IN (:accountIds)
        AND categoryType IN (:categoryTypes)
        LIMIT :limit
    """)
    suspend fun getCandidatesComptes(
        accountIds: List<Long>,
        categoryTypes: List<String>,
        limit: Int = 3000
    ): List<PlaylistItemEntity>

    // Titres d'un ou plusieurs numéros TheMovieDB (repère index_playlist_items_tmdbId, base version 16)
    @Query("""
        SELECT * FROM playlist_items
        WHERE tmdbId IN (:tmdbIds)
        AND accountId IN (:accountIds)
        AND categoryType IN (:categoryTypes)
        LIMIT :limit
    """)
    suspend fun parNumerosTmdb(
        tmdbIds: List<String>,
        accountIds: List<Long>,
        categoryTypes: List<String>,
        limit: Int = 300
    ): List<PlaylistItemEntity>

    @Query("SELECT COUNT(*) FROM playlist_items WHERE accountId = :accountId AND categoryType = :categoryType")
    suspend fun countByAccountAndType(accountId: Long, categoryType: String): Int

    // Comptage pour la boîte noire : titres de chaque compte et de chaque type, et combien ont un numéro TheMovieDB
    @Query("""
        SELECT accountId, categoryType, COUNT(*) AS total,
        SUM(CASE WHEN tmdbId IS NOT NULL AND tmdbId != '' AND tmdbId != '0' AND tmdbId != '0.0' THEN 1 ELSE 0 END) AS avecNumero
        FROM playlist_items
        GROUP BY accountId, categoryType
    """)
    suspend fun comptageNumeros(): List<ComptageIndex>
}

/** Une ligne du comptage de l'index : un compte, un type, ses titres et ceux qui ont un numéro TheMovieDB. */
data class ComptageIndex(
    val accountId: Long?,
    val categoryType: String,
    val total: Int,
    val avecNumero: Int
)
