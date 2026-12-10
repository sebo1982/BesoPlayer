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

    /**
     * Chaînes de plusieurs comptes qui mènent au guide [guide] (rappels d'émissions, 08/12/2026, util/RappelsEmissions) :
     * tri grossier dans l'index par les lettres de chaque nom du guide (les plus courts seulement), puis tri exact par
     * [be.sebo.besoplayer.util.RappelsEmissions.correspond]. Aucune liste complète n'est chargée.
     */
    suspend fun chainesDuGuide(
        guide: be.sebo.besoplayer.util.RappelsEmissions.Guide,
        accountIds: List<Long>,
        categoryTypes: List<String>
    ): List<PlaylistItem> {
        if (accountIds.isEmpty() || categoryTypes.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                val noms = be.sebo.besoplayer.util.RappelsEmissions.nomsAChercher(
                    guide.noms + be.sebo.besoplayer.util.NomChaine.normaliserPourGuide(guide.id)
                )
                val vus = HashSet<String>()
                val trouvees = ArrayList<PlaylistItem>()
                for (nom in noms) {
                    val motif = be.sebo.besoplayer.util.RappelsEmissions.motif(nom) ?: continue
                    val candidats = playlistItemDao.chainesParMotif(
                        motif, accountIds, categoryTypes, be.sebo.besoplayer.util.RappelsEmissions.MAX_CANDIDATS
                    )
                    for (e in candidats) {
                        if (!vus.add(e.id)) continue
                        if (be.sebo.besoplayer.util.RappelsEmissions.correspond(e.title, e.tvgId, guide)) trouvees.add(e.toPlaylistItem())
                    }
                }
                trouvees
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Erreur de recherche des chaînes d'une émission", e)
                emptyList()
            }
        }
    }

    suspend fun indexItems(accountId: Long, categoryType: String, items: List<PlaylistItem>) {
        withContext(Dispatchers.IO) {
            try {
                playlistItemDao.clearByAccountAndType(accountId, categoryType)
                if (items.isNotEmpty()) {
                    // Rangé sous le compte qui a téléchargé la liste (07/12/2026). Avant, le compte venait du titre : les
                    // films et séries Stalker reçus d'un bloc et les titres M3U n'en portent pas, ils étaient rangés sans
                    // compte et la recherche (comptes actifs seulement) ne les trouvait jamais (boîte noire du 07/12 :
                    // 6 097 films et 5 958 séries sans compte). Le titre rendu par la recherche s'ouvre aussi avec ce compte.
                    val entities = items.map { PlaylistItemEntity.fromPlaylistItem(it, categoryType).copy(accountId = accountId) }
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

    /** Titres des comptes trouvés pour une filmographie : chaque paire (œuvre, titre), et comment ils ont été trouvés. */
    data class TitresActeur(
        val paires: List<Pair<be.sebo.besoplayer.util.RechercheActeur.Oeuvre, PlaylistItem>>,
        val parNumero: Int,
        val parTitre: Int
    )

    /**
     * Les œuvres d'une filmographie présentes dans les comptes (10/12/2026, util/RechercheActeur) : par leur numéro
     * TheMovieDB d'abord, puis par leur titre français ou d'origine dans l'index plein texte, pour les comptes qui ne
     * numérotent pas leurs titres. [nature] dit si un titre de l'index est une série (vrai), un film (faux) ou ni l'un
     * ni l'autre (null) ; un numéro de film ne se cherche que dans les films, celui d'une série dans les séries.
     * Aucune liste complète n'est chargée.
     */
    suspend fun titresDesOeuvres(
        oeuvres: List<be.sebo.besoplayer.util.RechercheActeur.Oeuvre>,
        accountIds: List<Long>,
        nature: (String, PlaylistItem) -> Boolean?
    ): TitresActeur {
        if (oeuvres.isEmpty() || accountIds.isEmpty()) return TitresActeur(emptyList(), 0, 0)
        return withContext(Dispatchers.IO) {
            val paires = ArrayList<Pair<be.sebo.besoplayer.util.RechercheActeur.Oeuvre, PlaylistItem>>()
            val vus = HashSet<String>()
            var parNumero = 0
            try {
                // 1. Par numéro TheMovieDB
                for (serie in listOf(false, true)) {
                    val parId = oeuvres.filter { it.serie == serie }.associateBy { it.tmdbId.toString() }
                    if (parId.isEmpty()) continue
                    val types = be.sebo.besoplayer.util.RechercheComptes.typesIndex(if (serie) "series" else "vod")
                    val numeros = be.sebo.besoplayer.util.RechercheComptes.numerosPourIndex(parId.keys.toList())
                    for (paquet in numeros.chunked(400)) {
                        for (e in playlistItemDao.parNumerosTmdb(paquet, accountIds, types, 2000)) {
                            val item = e.toPlaylistItem()
                            if (nature(e.categoryType, item) != serie) continue
                            val o = parId[e.tmdbId.orEmpty().trim().removeSuffix(".0")] ?: continue
                            if (vus.add(e.id)) {
                                paires.add(o to item)
                                parNumero++
                            }
                        }
                    }
                }
                // 2. Par le titre, dans l'index plein texte
                val index = be.sebo.besoplayer.util.RechercheActeur.indexDesTitres(oeuvres)
                val types = (be.sebo.besoplayer.util.RechercheComptes.typesIndex("vod") +
                    be.sebo.besoplayer.util.RechercheComptes.typesIndex("series")).distinct()
                for (question in be.sebo.besoplayer.util.RechercheActeur.questionsFts(oeuvres)) {
                    val entites = try {
                        playlistItemDao.searchFtsComptes(question, accountIds, types, 500)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Question plein texte refusée (${question.take(60)}) : ${e.javaClass.simpleName}")
                        continue
                    }
                    for (e in entites) {
                        if (e.id in vus) continue
                        val item = e.toPlaylistItem()
                        val serie = nature(e.categoryType, item) ?: continue
                        val o = be.sebo.besoplayer.util.RechercheActeur.oeuvreDuTitre(item, serie, index) ?: continue
                        vus.add(e.id)
                        paires.add(o to item)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Erreur de recherche des titres d'une filmographie", e)
            }
            TitresActeur(paires, parNumero, paires.size - parNumero)
        }
    }

    /**
     * Le titre d'un dossier épinglé de l'accueil (07/12/2026) : par son numéro, rangé sous le même compte quand on le
     * connaît ; sinon par son nom (avec ou sans « [compte] » devant) dans ce compte, puis dans tous les comptes.
     * [accountId] = null quand le compte du dossier n'existe plus (dossier épinglé avant l'import d'une sauvegarde).
     * Null si rien n'est trouvé ou en cas d'erreur.
     */
    suspend fun titreDuDossier(
        id: String,
        titre: String,
        accountId: Long?,
        categoryTypes: List<String>
    ): be.sebo.besoplayer.data.model.PlaylistItemEntity? = withContext(Dispatchers.IO) {
        try {
            val parNumero = playlistItemDao.parId(id)
                ?.takeIf { accountId == null || it.accountId == null || it.accountId == accountId }
            if (parNumero != null || titre.isBlank() || categoryTypes.isEmpty()) return@withContext parNumero
            (if (accountId != null) playlistItemDao.parNomDuDossier(titre, accountId, categoryTypes) else null)
                ?: playlistItemDao.parNomDuDossier(titre, null, categoryTypes)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Erreur de lecture du titre d'un dossier épinglé", e)
            null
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

    /**
     * Efface les titres rangés sans compte, ou sous un compte supprimé, et leurs lignes plein texte (07/12/2026) : la
     * recherche ne les trouvait jamais. Rend le nombre de titres effacés, -1 en cas d'erreur.
     */
    suspend fun purgerSansCompte(): Int = withContext(Dispatchers.IO) {
        try {
            playlistItemDao.purgerSansCompte()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Erreur pendant l'effacement des titres sans compte", e)
            -1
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
