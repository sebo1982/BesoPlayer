package com.example.besoplayer.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.besoplayer.data.model.PlaylistItemEntity
import com.example.besoplayer.data.model.PlaylistItemFtsEntity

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
}
