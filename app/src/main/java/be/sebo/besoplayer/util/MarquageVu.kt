package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.data.model.PlaylistItem

/**
 * Films et épisodes marqués « vu » ou « non vu » à la main, depuis le menu d'options de l'appui long
 * (demande de Sébastien du 01/12/2026 : un film, un épisode, une saison complète ou une série).
 *
 * « Vu » = une progression arrivée au bout (position = durée), rangée sous le même identifiant que la lecture
 * (TitresMedia.getUniversalId) : les repères verts des listes et de la fiche, le « prochain épisode » et la reprise
 * la lisent sans rien changer. « Non vu » = la progression est effacée, le titre repart du début.
 * Fonctions pures, testées dans MarquageVuTest.
 */
object MarquageVu {
    /**
     * Durée notée quand le titre n'a jamais été lancé (la vraie durée n'est connue qu'à la lecture). Position et
     * durée valent 1 ms : vu à 100 % pour les listes, la fiche et le prochain épisode ; jamais repris en cours
     * (la reprise demande plus de 30 s jouées et plus de 30 s restantes). Aucune barre de progression ne la montre.
     */
    const val DUREE_INCONNUE_MS = 1L

    /** Ce que l'appui long peut marquer : le titre lui-même (film, épisode), une saison, une série entière, ou rien. */
    enum class Portee { TITRE, SAISON, SERIE, AUCUNE }

    /** Identifiant de progression d'un épisode : « …_s2_e5 » (TitresMedia.getUniversalId). */
    private val REGEX_EPISODE = Regex("_s\\d+_e[^_]*$")

    /**
     * Ce que le menu propose pour ce titre, d'après l'identifiant sous lequel la lecture range sa progression :
     * un film ou un épisode se marque seul ; un dossier de série marque toute la série, un dossier de saison sa saison.
     * Jamais une chaîne, une radio, une catégorie, un dossier de films ou un résultat TheMovieDB hors catalogue.
     */
    fun portee(item: PlaylistItem): Portee {
        if (item.isRadio || item.isLive || item.url.startsWith("tmdb://")) return Portee.AUCUNE
        if (item.id.contains("_cat_") || item.id.contains("_category_") || item.id.startsWith("folder_internal_category_") ||
            item.url.startsWith("folder://account_root_")) return Portee.AUCUNE
        val dossier = item.isFolder || item.id.startsWith("folder_") || item.id.contains("_folder_") || item.url.startsWith("folder://")
        val id = TitresMedia.getUniversalId(item)
        return when {
            id.startsWith("tmdb_show_") || id.startsWith("fingerprint_series_") -> when {
                REGEX_EPISODE.containsMatchIn(id) -> if (dossier) Portee.AUCUNE else Portee.TITRE
                estDossierDeSaison(item) -> Portee.SAISON
                else -> Portee.SERIE
            }
            !dossier && (id.startsWith("tmdb_movie_") || id.startsWith("imdb_movie_") || id.startsWith("fingerprint_movie_")) -> Portee.TITRE
            else -> Portee.AUCUNE
        }
    }

    /** Dossier d'une seule saison (Xtream, Stalker), avec un numéro de saison lisible. */
    fun estDossierDeSaison(item: PlaylistItem): Boolean =
        (item.id.contains("folder_series_season_") || item.id.contains("folder_series_episodes_")) && numeroSaison(item) != null

    /** Ce que le menu propose pour un ou plusieurs titres. */
    data class Etat(val tousVus: Boolean, val unCommence: Boolean) {
        /** « Marquer comme vu » : il reste au moins un titre pas fini. */
        val proposerVu: Boolean get() = !tousVus
        /** « Marquer comme non vu » : au moins un titre a une progression (en cours ou vu). */
        val proposerNonVu: Boolean get() = unCommence
    }

    fun etat(titres: List<PlaylistItem>, progression: (PlaylistItem) -> PlaybackProgress?): Etat {
        // Rien à marquer (saison encore en chargement) : le menu ne propose ni « vu » ni « non vu »
        if (titres.isEmpty()) return Etat(tousVus = true, unCommence = false)
        val progressions = titres.map(progression)
        return Etat(
            tousVus = progressions.all { ProchainEpisode.estVu(it) },
            unCommence = progressions.any { it != null }
        )
    }

    /**
     * Les titres dans l'ordre de visionnage : saison puis épisode quand on lit leurs numéros, sinon l'ordre reçu
     * (tri stable : deux titres sans numéro gardent leur ordre).
     */
    fun dansLOrdre(titres: List<PlaylistItem>): List<PlaylistItem> =
        titres.sortedWith(compareBy<PlaylistItem>({ numeroSaison(it) ?: Int.MAX_VALUE }, { numeroEpisode(it) ?: Int.MAX_VALUE }))

    /**
     * Les progressions « vu » à enregistrer, dans l'ordre de visionnage. L'heure avance d'une milliseconde par titre :
     * le dernier marqué est le plus récent, donc le « prochain épisode » de la fiche propose celui d'après.
     * La durée déjà connue d'un titre (lecture commencée) est reprise ; sinon DUREE_INCONNUE_MS.
     * [titreSerie] complète le nom de série d'un épisode qui n'en a pas (repère vert du dossier de la série).
     */
    fun progressionsVues(
        titres: List<PlaylistItem>,
        profilId: String,
        idUniversel: (PlaylistItem) -> String,
        existante: (PlaylistItem) -> PlaybackProgress?,
        titreSerie: String? = null,
        maintenant: Long = System.currentTimeMillis()
    ): List<PlaybackProgress> {
        val vus = HashSet<String>()
        val resultat = ArrayList<PlaybackProgress>(titres.size)
        dansLOrdre(titres).forEach { titre ->
            val id = idUniversel(titre)
            if (!vus.add(id)) return@forEach
            val avant = existante(titre)
            val duree = avant?.durationMs?.takeIf { it > 0 } ?: DUREE_INCONNUE_MS
            resultat += PlaybackProgress(
                profileId = profilId,
                mediaId = id,
                positionMs = duree,
                durationMs = duree,
                lastUpdated = maintenant + resultat.size,
                seriesTitle = titre.seriesTitle ?: avant?.seriesTitle ?: titreSerie,
                tmdbId = titre.tmdbId ?: avant?.tmdbId
            )
        }
        return resultat
    }

    /** Les identifiants à effacer pour « non vu » : l'identifiant universel et, s'il diffère, l'identifiant brut (repli des listes). */
    fun identifiantsAEffacer(titres: List<PlaylistItem>, idUniversel: (PlaylistItem) -> String): List<String> =
        titres.flatMap { listOf(idUniversel(it), it.id) }.distinct()

    /** Les épisodes d'une saison parmi ceux d'une série, d'après leur numéro de saison. */
    fun episodesDeLaSaison(episodes: List<PlaylistItem>, saison: Int): List<PlaylistItem> =
        episodes.filter { numeroSaison(it) == saison }

    /** Texte du message affiché après le marquage. */
    fun message(nombre: Int, vu: Boolean, titre: String?): String {
        val etat = if (vu) "vu" else "non vu"
        return when {
            nombre <= 0 -> "Aucun épisode trouvé"
            nombre == 1 && !titre.isNullOrBlank() -> "« $titre » marqué comme $etat ✅"
            !titre.isNullOrBlank() -> "$titre : $nombre épisodes marqués comme ${etat}s ✅"
            else -> "$nombre titres marqués comme ${etat}s ✅"
        }
    }

    fun numeroSaison(titre: PlaylistItem): Int? =
        (titre.seasonNumber?.takeIf { it.isNotBlank() } ?: TitresMedia.parseSeasonNumber(titre.title, titre.group, titre.id))
            ?.trim()?.toIntOrNull()

    fun numeroEpisode(titre: PlaylistItem): Int? = TitresMedia.parseEpisodeNumber(titre.title).trim().toIntOrNull()
}
