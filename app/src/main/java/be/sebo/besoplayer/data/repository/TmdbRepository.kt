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

    // Mémoire des recherches récentes (29/11/2026) : la même recherche ne repart pas chez TheMovieDB, 100 au plus
    private val memoNumeros = object : LinkedHashMap<String, List<String>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?): Boolean = size > 100
    }

    /**
     * Numéros TheMovieDB des films ([serie] faux) ou des séries ([serie] vrai) qui répondent à une recherche, dans
     * l'ordre de TheMovieDB, [max] au plus (29/11/2026, util/RechercheComptes) : les premiers résultats, pas seulement
     * le premier (« Vigil » désigne plusieurs œuvres). Films et séries à part : un même numéro désigne un film ET une
     * série différente. Vide sans clé, sans réseau ou en cas d'erreur : la recherche par le titre reste.
     */
    suspend fun numerosRecherche(texte: String, serie: Boolean, max: Int = 8): List<String> {
        val t = texte.trim()
        if (t.isEmpty()) return emptyList()
        val cle = (if (serie) "s:" else "f:") + t.lowercase()
        synchronized(memoNumeros) { memoNumeros[cle] }?.let { return it }
        return try {
            val key = tmdbSettings.apiKey.first() ?: return emptyList()
            val reponse = if (serie) tmdbApiService.searchTv(key, t) else tmdbApiService.searchMovie(key, t)
            val numeros = reponse.results.asSequence().map { it.id }.filter { it > 0 }.distinct().take(max)
                .map { it.toString() }.toList()
            synchronized(memoNumeros) { memoNumeros[cle] = numeros }
            numeros
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TmdbRepository", "Recherche TheMovieDB impossible : ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    // Mémoire des numéros exacts (05/12/2026) : un même titre ne repart pas chez TheMovieDB, 100 au plus
    private val memoExacts = object : LinkedHashMap<String, Int?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int?>?): Boolean = size > 100
    }

    /**
     * Numéro TheMovieDB d'une œuvre dont le nom correspond EXACTEMENT (util/RechercheTmdb.choisir), pour la reconnaître
     * chez Trakt quand le fournisseur ne donne aucun numéro (05/12/2026 : « La casa de papel (FR) » introuvable chez
     * Trakt, qui la range sous « Money Heist »). Une seule recherche, sans l'année (elle sert au choix, à un an près).
     * Succès null = rien d'exact ; échec = réseau ou TheMovieDB indisponible, à réessayer plus tard.
     */
    suspend fun numeroExact(requete: be.sebo.besoplayer.util.RechercheTmdb.Requete, serie: Boolean): Result<Int?> {
        val texte = requete.texte.trim()
        if (texte.isEmpty()) return Result.success(null)
        val cle = (if (serie) "s:" else "f:") + texte.lowercase() + ":" + (requete.annee ?: "")
        synchronized(memoExacts) {
            if (memoExacts.containsKey(cle)) return Result.success(memoExacts[cle])
        }
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.success(null)
            val resultats = if (serie) tmdbApiService.searchTv(key, texte).results else tmdbApiService.searchMovie(key, texte).results
            val numero = be.sebo.besoplayer.util.RechercheTmdb.choisir(resultats, texte, requete.annee, serie)
            synchronized(memoExacts) { memoExacts[cle] = numero }
            Result.success(numero)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TmdbRepository", "Numéro TheMovieDB impossible pour l'instant : ${e.javaClass.simpleName}")
            Result.failure(e)
        }
    }

    // ── Recherche par acteur (10/12/2026, util/RechercheActeur) : les 100 dernières recherches et filmographies restent
    // en mémoire, comme les titres. Une erreur n'est pas gardée : la demande repartira la fois suivante.
    private val memoPersonnes = object : LinkedHashMap<String, List<be.sebo.besoplayer.data.model.TmdbPersonne>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<be.sebo.besoplayer.data.model.TmdbPersonne>>?): Boolean = size > 100
    }
    private val memoFilmographies = object : LinkedHashMap<Int, be.sebo.besoplayer.data.model.TmdbCreditsPersonne>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, be.sebo.besoplayer.data.model.TmdbCreditsPersonne>?): Boolean = size > 100
    }

    /** Personnes dont le nom répond à [texte] (acteurs, réalisateurs…), dans l'ordre de TheMovieDB. Vide sans clé ou sans réseau. */
    suspend fun chercherPersonnes(texte: String): List<be.sebo.besoplayer.data.model.TmdbPersonne> {
        val t = texte.trim()
        if (t.isEmpty()) return emptyList()
        val cle = t.lowercase()
        synchronized(memoPersonnes) { memoPersonnes[cle] }?.let { return it }
        return try {
            val key = tmdbSettings.apiKey.first() ?: return emptyList()
            val personnes = tmdbApiService.searchPerson(key, t).results.orEmpty()
            synchronized(memoPersonnes) { memoPersonnes[cle] = personnes }
            personnes
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TmdbRepository", "Recherche de personnes impossible : ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    /** Filmographie complète d'une personne (rôles et postes techniques, films et séries). Null sans clé ou sans réseau. */
    suspend fun filmographie(personneId: Int): be.sebo.besoplayer.data.model.TmdbCreditsPersonne? {
        if (personneId <= 0) return null
        synchronized(memoFilmographies) { memoFilmographies[personneId] }?.let { return it }
        return try {
            val key = tmdbSettings.apiKey.first() ?: return null
            val credits = tmdbApiService.getPersonCredits(personneId, key)
            synchronized(memoFilmographies) { memoFilmographies[personneId] = credits }
            credits
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TmdbRepository", "Filmographie impossible : ${e.javaClass.simpleName}")
            null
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
     * Fiche d'un film ou d'une série d'après son titre (23/11/2026) : recherche ciblée (films ou séries, avec
     * l'année si on la connaît), puis la fiche complète par son numéro, qui apporte acteurs et réalisateur.
     * Avant : recherche générale du titre presque brut, qui ne trouvait rien avec « |FR| » devant (mesuré : 0 résultat
     * pour « |FR| The Revenant », 23 pour « The Revenant ») et ne rapportait jamais les acteurs.
     * Sans année, la recherche générale reste le dernier recours, comme avant. Avec une année, pas de repli sans
     * elle : « Flush » sans année désigne une autre œuvre que « Flush (2025) ».
     */
    suspend fun chercherFiche(requete: be.sebo.besoplayer.util.RechercheTmdb.Requete, serie: Boolean): Result<TmdbItem?> {
        if (requete.texte.isBlank()) return Result.success(null)
        return try {
            val key = tmdbSettings.apiKey.first() ?: return Result.failure(Exception("Clé API TMDB manquante"))
            val cible = if (serie) tmdbApiService.searchTv(key, requete.texte, requete.annee).results.firstOrNull()
                        else tmdbApiService.searchMovie(key, requete.texte, requete.annee).results.firstOrNull()
            val trouve = cible
                ?: if (requete.annee == null) tmdbApiService.searchMulti(key, requete.texte).results.firstOrNull() else null
            if (trouve == null) return Result.success(null)
            // Fiche complète (acteurs, réalisateur), seulement quand on sait si c'est un film ou une série
            val complet = if (cible != null) {
                try {
                    if (serie) tmdbApiService.getTvDetails(trouve.id.toString(), key)
                    else tmdbApiService.getMovieDetails(trouve.id.toString(), key)
                } catch (e: Exception) { null }
            } else null
            Result.success(complet ?: trouve)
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
