package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem

/**
 * Textes de la ligne d'infos d'une fiche (07/12/2026, demande de Sébastien : genre, saisons et épisodes sur une
 * seule ligne). Avant : « 1 Saisons • 0 Épisodes » (pluriel fixe, épisodes à 0 pendant leur chargement).
 */
object InfosFiche {
    /**
     * « 1 saison • 6 épisodes », « 3 saisons • 1 épisode ».
     * Le nombre d'épisodes est omis tant qu'aucun n'est chargé (0) : « 2 saisons ».
     */
    fun saisonsEtEpisodes(saisons: Int, episodes: Int): String {
        val s = if (saisons <= 1) "$saisons saison" else "$saisons saisons"
        if (episodes <= 0) return s
        val e = if (episodes == 1) "1 épisode" else "$episodes épisodes"
        return "$s • $e"
    }

    private val REGEX_SEASON = Regex("(?i)\\bseason\\s*0*(\\d+)")
    private val REGEX_SPECIAUX = Regex("(?i)^\\s*specials?\\s*$")

    /**
     * Nom d'une saison tel qu'il s'affiche (07/12/2026, Sébastien : écrire « season » en français, « saison »).
     * Les serveurs Xtream et Stalker envoient « Season 1 » : il devient « Saison 1 » (« Season 01 » aussi),
     * « Specials » devient « Épisodes spéciaux », le reste est gardé tel quel.
     * Affichage SEULEMENT : le nom reçu reste la clé des épisodes de la saison (MediaDetail.episodes) et de son choix.
     */
    fun nomSaison(titre: String): String {
        if (REGEX_SPECIAUX.matches(titre)) return "Épisodes spéciaux"
        val m = REGEX_SEASON.find(titre) ?: return titre
        return titre.substring(0, m.range.first) + "Saison " + m.groupValues[1] + titre.substring(m.range.last + 1)
    }

    /**
     * Cet élément ouvre-t-il la fiche d'une SÉRIE ? Une seule règle pour tous les comptes (Xtream, Stalker, Enigma,
     * M3U, TheMovieDB), utilisée par le chargement de la fiche, son aperçu et son affichage (07/12/2026).
     */
    fun estSerie(item: PlaylistItem): Boolean =
        TitresMedia.isSeriesItem(item) || item.id.contains("folder_series_info_") || item.id.contains("folder_m3u_series_name_")

    /**
     * La fiche se dessine-t-elle en fiche de série (saisons, épisodes, « Visionner » et cœur) ?
     * Oui quand les saisons sont là, ET pendant leur chargement si l'élément est une série (07/12/2026, Sébastien :
     * « j'ai d'abord l'ancienne affiche visible 1 seconde avec regarder, ajouter en favoris, rechercher d'autres
     * sources » ; avant, une fiche sans saisons était dessinée comme celle d'un film tant qu'elles n'étaient pas là).
     * Un film en chargement, ou une série dont les saisons n'ont pas pu être lues, garde la fiche d'un film.
     */
    fun ficheDeSerie(saisonsPresentes: Boolean, saisonsEnChargement: Boolean, estSerie: Boolean): Boolean =
        saisonsPresentes || (saisonsEnChargement && estSerie)
}
