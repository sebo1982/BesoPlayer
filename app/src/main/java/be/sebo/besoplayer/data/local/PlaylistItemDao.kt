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

    // --- Titres sans compte (07/12/2026) : rangés avant que l'index ne prenne le compte qui télécharge la liste
    // (films et séries Stalker reçus d'un bloc, titres M3U), ou restés d'un compte supprimé. La recherche ne prend que
    // les comptes actifs : elle ne les trouvait jamais. Leurs lignes plein texte s'étaient aussi accumulées, une
    // série par mise à jour (l'effacement par compte ne les voyait pas).

    @Query("DELETE FROM playlist_items_fts WHERE itemId IN (SELECT id FROM playlist_items WHERE accountId IS NULL OR accountId NOT IN (SELECT id FROM m3u_accounts))")
    suspend fun deleteFtsSansCompte(): Int

    @Query("DELETE FROM playlist_items WHERE accountId IS NULL OR accountId NOT IN (SELECT id FROM m3u_accounts)")
    suspend fun deleteSansCompte(): Int

    @Query("DELETE FROM playlist_items_fts WHERE itemId NOT IN (SELECT id FROM playlist_items)")
    suspend fun deleteFtsOrphelins(): Int

    @Transaction
    suspend fun purgerSansCompte(): Int {
        deleteFtsSansCompte()
        val effaces = deleteSansCompte()
        deleteFtsOrphelins()
        return effaces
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

    // Rappels d'émissions (08/12/2026, util/RappelsEmissions) : chaînes dont le nom ou l'identifiant tvg-id contient les
    // lettres d'un nom du guide, dans l'ordre (motif « %t%f%1% »), dans plusieurs comptes. Tri grossier : le tri exact
    // (RappelsEmissions.correspond) suit. Aucun changement de la base.
    @Query("""
        SELECT * FROM playlist_items
        WHERE accountId IN (:accountIds)
        AND categoryType IN (:categoryTypes)
        AND (title LIKE :motif OR tvgId LIKE :motif)
        LIMIT :limit
    """)
    suspend fun chainesParMotif(
        motif: String,
        accountIds: List<Long>,
        categoryTypes: List<String>,
        limit: Int = 5000
    ): List<PlaylistItemEntity>

    // Un titre par son numéro (dossier épinglé de l'accueil : sa série, son affiche, son résumé ; 07/12/2026)
    @Query("SELECT * FROM playlist_items WHERE id = :id LIMIT 1")
    suspend fun parId(id: String): PlaylistItemEntity?

    // Un titre par le nom d'un dossier épinglé, dans un compte, ou dans tous les comptes si accountId est null (dossier
    // dont le numéro ou le compte a changé, par exemple après l'import d'une sauvegarde qui recrée les comptes avec
    // d'autres numéros ; 07/12/2026). La liste range ses titres avec le nom du compte devant (« [Prime] |FR| … ») et
    // garde le nom d'origine dans seriesTitle ; un dossier épinglé, lui, porte le nom d'origine : les trois formes
    // sont comparées. Avant (07/12 22:43) : « title = nom exact » seul, qui ne trouvait jamais un titre préfixé.
    // Un titre avec une affiche en ligne passe en premier.
    @Query("""
        SELECT * FROM playlist_items
        WHERE categoryType IN (:categoryTypes)
        AND (:accountId IS NULL OR accountId = :accountId)
        AND (
            seriesTitle = :titre
            OR title = :titre
            OR (substr(title, 1, 1) = '[' AND substr(title, instr(title, '] ') + 2) = :titre)
        )
        ORDER BY CASE WHEN logo LIKE 'http%' THEN 0 ELSE 1 END
        LIMIT 1
    """)
    suspend fun parNomDuDossier(titre: String, accountId: Long?, categoryTypes: List<String>): PlaylistItemEntity?

    @Query("SELECT COUNT(*) FROM playlist_items WHERE accountId = :accountId AND categoryType = :categoryType")
    suspend fun countByAccountAndType(accountId: Long, categoryType: String): Int

    // Comptage pour la boîte noire : titres de chaque compte et de chaque type, combien ont un numéro TheMovieDB, et
    // combien ont des acteurs donnés par le serveur (10/12/2026 : mesure qui décide si un index des acteurs vaut un
    // changement de la base, util/RechercheActeur). « cast » est un mot de SQL : entre accents graves.
    @Query("""
        SELECT accountId, categoryType, COUNT(*) AS total,
        SUM(CASE WHEN tmdbId IS NOT NULL AND tmdbId != '' AND tmdbId != '0' AND tmdbId != '0.0' THEN 1 ELSE 0 END) AS avecNumero,
        SUM(CASE WHEN `cast` IS NOT NULL AND TRIM(`cast`) != '' AND `cast` != 'N/A' THEN 1 ELSE 0 END) AS avecActeurs
        FROM playlist_items
        GROUP BY accountId, categoryType
    """)
    suspend fun comptageNumeros(): List<ComptageIndex>
}

/** Une ligne du comptage de l'index : un compte, un type, ses titres, ceux qui ont un numéro TheMovieDB et des acteurs. */
data class ComptageIndex(
    val accountId: Long?,
    val categoryType: String,
    val total: Int,
    val avecNumero: Int,
    val avecActeurs: Int
)
