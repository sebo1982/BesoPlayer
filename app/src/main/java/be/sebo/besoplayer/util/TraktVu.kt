package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.trakt.TraktAvancementSerie
import be.sebo.besoplayer.data.trakt.TraktHistoriqueDemande
import be.sebo.besoplayer.data.trakt.TraktHistoriqueEpisode
import be.sebo.besoplayer.data.trakt.TraktHistoriqueFilm
import be.sebo.besoplayer.data.trakt.TraktHistoriqueSaison
import be.sebo.besoplayer.data.trakt.TraktHistoriqueSerie
import be.sebo.besoplayer.data.trakt.TraktIds
import be.sebo.besoplayer.data.trakt.TraktVuEnAttente
import be.sebo.besoplayer.data.trakt.TraktVuEpisode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Un « vu » marqué à la main part aussi dans l'historique Trakt du compte relié sur l'appareil (demande de
 * Sébastien du 02/12/2026, « vas y » après « L'envoi de mes "vu" a trakt ? »). Choix faits avec lui :
 *  - seulement le « vu » : le « non vu » reste dans BesoPlayer, car Trakt ne sait retirer que TOUTES les lectures
 *    d'un titre, même celles faites ailleurs ;
 *  - daté du moment du marquage.
 * D'après la doc officielle de Trakt (Sync > Add to History) : Trakt ne vérifie pas les doublons, c'est à l'appli de
 * ne pas renvoyer une lecture : on lit d'abord ce que l'historique a déjà. Un envoi par film ou par série, et une
 * seconde entre deux envois (limite des envois : un par seconde). Ce qui n'a pas pu partir attend dans une file.
 * Fonctions pures, testées dans TraktVuTest.
 */
object TraktVu {
    const val FILM = "movie"
    const val SERIE = "show"

    /** Un « vu » qui n'a pas pu partir est réessayé à chaque ouverture, 10 fois et 30 jours au plus. */
    const val ESSAIS_MAX = 10
    const val GARDE_MS = 30L * 24 * 3600 * 1000

    /** Taille de la file d'attente : au-delà, les plus anciens sortent. */
    const val FILE_MAX = 100

    /** Trakt accepte un envoi par seconde (AUTHED_API_POST_LIMIT). */
    const val PAUSE_ENTRE_ENVOIS_MS = 1100L

    /**
     * Ce que donne un marquage : les envois, le nombre d'épisodes laissés de côté faute de numéro lisible, et le
     * nombre de titres ni film ni épisode (rien à envoyer pour eux).
     */
    data class Resultat(val envois: List<TraktVuEnAttente>, val sansNumero: Int, val autres: Int = 0)

    /**
     * Une ligne de journal par « vu » marqué, même quand rien ne part (05/12/2026) : le 02/12 et le 05/12, des « vu »
     * du S25 n'ont laissé aucune trace, et rien ne disait où l'envoi s'était arrêté.
     */
    fun resume(r: Resultat): String {
        val films = r.envois.count { it.type == FILM }
        val series = r.envois.filter { it.type == SERIE }
        val episodes = series.sumOf { it.episodes.orEmpty().size }
        return "Trakt : « vu » reçu : $films film(s), ${series.size} série(s) ($episodes épisode(s)), " +
            "${r.sansNumero} sans numéro, ${r.autres} ni film ni épisode"
    }

    /** Date UTC au format de Trakt, « 2026-12-02T09:31:00.000Z » (sans java.time : Android 7 n'en a pas ici). */
    fun dateTrakt(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

    /**
     * Saison et numéro d'un épisode pour Trakt, ou null quand le titre n'a aucun numéro d'épisode : jamais
     * « épisode 1 » au hasard. Saison inconnue = saison 1, comme le suivi de lecture l'a toujours fait.
     */
    fun numeros(titre: PlaylistItem): TraktVuEpisode? {
        val numero = TitresMedia.parseEpisodeNumberOuNull(titre.title)?.trim()?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val saison = MarquageVu.numeroSaison(titre)?.takeIf { it >= 0 } ?: 1
        return TraktVuEpisode(saison, numero)
    }

    /** Numéro TheMovieDB lisible (« 1396 », « 1396.0 »), jamais « 0 ». */
    fun numeroTmdb(brut: String?): Int? =
        brut?.trim()?.substringBefore(".")?.toIntOrNull()?.takeIf { it > 0 }

    /** Numéro IMDb lisible (« tt0903747 »), jamais « N/A ». */
    fun numeroImdb(brut: String?): String? =
        brut?.trim()?.takeIf { Regex("tt\\d+").matches(it) }

    /**
     * Nom et année d'un titre pour le reconnaître chez Trakt (05/12/2026) : étiquettes de langue retirées (« |FR| »,
     * « (FR) »), année à part, ARTICLE GARDÉ. Avant : TitresMedia.cleanTitle, qui retire tout mot de 2 ou 3 lettres en
     * tête et gardait « (FR) » : « La casa de papel (FR) » partait en « casa de papel (FR) », introuvable.
     */
    fun nomPourTrakt(brut: String): Pair<String, Int?> {
        val r = RechercheTmdb.requete(brut)
        val nom = r.texte.ifBlank { TitresMedia.cleanTitle(brut).ifBlank { brut } }
        return nom to (r.annee ?: TitresMedia.extractYear(brut))
    }

    /**
     * Les envois d'un marquage « vu » : un par film, un par série avec ses épisodes (dans l'ordre, sans doublon).
     * [titreSerie] = nom de la série donné par la fiche, pour un épisode qui n'en a pas. Un épisode ne porte que le
     * numéro TheMovieDB de sa série (Xtream, Enigma) : son numéro IMDb éventuel peut être celui de l'épisode, il
     * n'est pas utilisé.
     */
    fun envois(titres: List<PlaylistItem>, titreSerie: String?, maintenant: Long): Resultat {
        val vuLe = dateTrakt(maintenant)
        val films = LinkedHashMap<String, TraktVuEnAttente>()
        val series = LinkedHashMap<String, TraktVuEnAttente>()
        val episodes = LinkedHashMap<String, LinkedHashSet<TraktVuEpisode>>()
        var sansNumero = 0
        var autres = 0
        titres.forEach { t ->
            val tmdb = numeroTmdb(t.tmdbId)
            if (TitresMedia.isEpisode(t)) {
                val ep = numeros(t)
                if (ep == null) {
                    sansNumero++
                    return@forEach
                }
                val brut = titreSerie?.takeIf { it.isNotBlank() } ?: t.seriesTitle?.takeIf { it.isNotBlank() } ?: TitresMedia.parseSeriesName(t.title)
                val (nom, annee) = nomPourTrakt(brut)
                val cle = tmdb?.let { "tmdb:$it" } ?: "nom:${nom.lowercase()}:${annee ?: ""}"
                series.getOrPut(cle) { TraktVuEnAttente(SERIE, nom, annee, tmdb, null, null, vuLe, maintenant) }
                episodes.getOrPut(cle) { LinkedHashSet() } += ep
            } else if (TitresMedia.isMovieItem(t)) {
                val imdb = numeroImdb(t.imdbId)
                val (nom, annee) = nomPourTrakt(t.title)
                val cle = tmdb?.let { "tmdb:$it" } ?: imdb?.let { "imdb:$it" } ?: "nom:${nom.lowercase()}:${annee ?: ""}"
                films.getOrPut(cle) { TraktVuEnAttente(FILM, nom, annee, tmdb, imdb, null, vuLe, maintenant) }
            } else {
                autres++
            }
        }
        val avecEpisodes = series.map { (cle, s) ->
            s.copy(episodes = episodes[cle].orEmpty().sortedWith(compareBy<TraktVuEpisode>({ it.saison }, { it.numero })))
        }
        return Resultat(films.values.toList() + avecEpisodes, sansNumero, autres)
    }

    /** Épisodes déjà vus d'après l'avancement de la série sur Trakt. */
    fun dejaVus(avancement: TraktAvancementSerie?): Set<TraktVuEpisode> =
        avancement?.seasons.orEmpty().flatMap { s ->
            s.episodes.orEmpty().filter { it.completed }.map { TraktVuEpisode(s.number, it.number) }
        }.toSet()

    /** Ce qui reste à envoyer d'une série sans les épisodes déjà dans l'historique ; null s'il ne reste rien. */
    fun aEnvoyer(envoi: TraktVuEnAttente, dejaVus: Set<TraktVuEpisode>): TraktVuEnAttente? {
        if (envoi.type != SERIE) return envoi
        val reste = envoi.episodes.orEmpty().filter { it !in dejaVus }
        return if (reste.isEmpty()) null else envoi.copy(episodes = reste)
    }

    /** La demande d'ajout à l'historique, pour le titre reconnu par Trakt sous [traktId]. */
    fun demande(envoi: TraktVuEnAttente, traktId: Int): TraktHistoriqueDemande {
        val ids = TraktIds(trakt = traktId)
        if (envoi.type == FILM) return TraktHistoriqueDemande(movies = listOf(TraktHistoriqueFilm(ids, envoi.vuLe)))
        val saisons = envoi.episodes.orEmpty().groupBy { it.saison }.toSortedMap().map { (saison, eps) ->
            TraktHistoriqueSaison(saison, eps.map { it.numero }.distinct().sorted().map { TraktHistoriqueEpisode(it, envoi.vuLe) })
        }
        return TraktHistoriqueDemande(shows = listOf(TraktHistoriqueSerie(ids, saisons)))
    }

    enum class Issue { REUSSI, A_REESSAYER, ABANDON }

    /** Sens d'une réponse de Trakt ; [code] null = l'appel n'a pas pu partir (réseau, compte pas relié). */
    fun issue(code: Int?): Issue = when {
        code == null -> Issue.A_REESSAYER
        code in 200..299 -> Issue.REUSSI
        // Accès refusé même après renouvellement, délai, trop de demandes, panne de Trakt : plus tard
        code == 401 || code == 408 || code == 429 || code >= 500 -> Issue.A_REESSAYER
        // Inconnu (404), limite du compte (420), demande refusée (400, 422) : renvoyer ne changerait rien
        else -> Issue.ABANDON
    }

    /** Un envoi en attente garde sa chance tant qu'il n'a pas épuisé ses essais ni ses 30 jours. */
    fun garder(envoi: TraktVuEnAttente, maintenant: Long): Boolean =
        envoi.essais < ESSAIS_MAX && maintenant - envoi.creeLe < GARDE_MS

    /** La file d'attente avec les nouveaux envois à la fin, bornée à FILE_MAX (les plus anciens sortent). */
    fun fusionner(file: List<TraktVuEnAttente>, nouveaux: List<TraktVuEnAttente>): List<TraktVuEnAttente> =
        (file + nouveaux).takeLast(FILE_MAX)

    // --- Messages pour l'écran ---

    fun messageAjout(envoi: TraktVuEnAttente, ajoutes: Int, dejaLa: Int, inconnus: Int): String {
        val base = when {
            envoi.type == FILM -> "Trakt : « ${envoi.titre} » ajouté à l'historique ✅"
            ajoutes == 1 -> "Trakt : 1 épisode de « ${envoi.titre} » ajouté à l'historique ✅"
            else -> "Trakt : $ajoutes épisodes de « ${envoi.titre} » ajoutés à l'historique ✅"
        }
        val details = buildList {
            if (dejaLa > 0) add(if (dejaLa == 1) "1 déjà présent" else "$dejaLa déjà présents")
            if (inconnus > 0) add(if (inconnus == 1) "1 inconnu de Trakt" else "$inconnus inconnus de Trakt")
        }
        return if (details.isEmpty()) base else "$base (${details.joinToString(", ")})"
    }

    fun messageDejaLa(envoi: TraktVuEnAttente): String = "Trakt : « ${envoi.titre} » est déjà dans l'historique"

    fun messageIntrouvable(envoi: TraktVuEnAttente): String = "Trakt : « ${envoi.titre} » introuvable, rien envoyé"

    fun messageRefus(envoi: TraktVuEnAttente, code: Int?): String = "Trakt a refusé « ${envoi.titre} » (erreur $code)"

    fun messagePlusTard(): String = "Trakt injoignable : le « vu » partira à la prochaine ouverture"

    fun messageSansNumero(nombre: Int): String =
        if (nombre == 1) "Trakt : 1 épisode sans numéro lisible, non envoyé" else "Trakt : $nombre épisodes sans numéro lisible, non envoyés"
}
