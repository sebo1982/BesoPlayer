package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.data.model.PlaylistItem

/**
 * L'épisode à proposer dans la fiche d'une série (lot 4b4, 17/11/2026, demande de Sébastien).
 * C'est l'épisode regardé le plus récemment qui décide :
 * - arrêté avant 90 % : on le reprend ;
 * - vu à 90 % ou plus : on passe au suivant, dans l'ordre des saisons puis des épisodes ;
 * - c'était le dernier de la série : on repart du premier.
 * Rien de commencé : le premier épisode.
 * Fonctions pures, testées dans ProchainEpisodeTest.
 */
object ProchainEpisode {
    /** Part de l'épisode à partir de laquelle il compte comme vu. */
    const val SEUIL_VU = 0.90

    /** En dessous de 10 secondes, l'épisode compte comme pas commencé (même repère que WatchStatus). */
    const val DEBUT_MS = 10_000L

    fun estVu(p: PlaybackProgress?): Boolean =
        p != null && p.durationMs > 0 && p.positionMs >= p.durationMs * SEUIL_VU

    fun estEntame(p: PlaybackProgress?): Boolean =
        p != null && p.positionMs > DEBUT_MS && !estVu(p)

    /**
     * Les épisodes dans l'ordre de visionnage : saisons de la plus ancienne à la plus récente.
     * Même ordre que la fiche, à l'envers (util/OrdreSaisons, 07/12/2026) : avant, sur un compte Stalker, les saisons
     * à égalité se suivaient par ordre alphabétique et la saison 10 venait juste après la saison 1.
     */
    fun dansLOrdre(saisons: List<PlaylistItem>, episodes: Map<String, List<PlaylistItem>>): List<PlaylistItem> {
        val triees = saisons.sortedWith(OrdreSaisons.plusAncienneDabord)
        return if (triees.isNotEmpty()) triees.flatMap { episodes[it.title] ?: emptyList() } else episodes.values.flatten()
    }

    fun choisir(episodes: List<PlaylistItem>, progression: (PlaylistItem) -> PlaybackProgress?): PlaylistItem? {
        if (episodes.isEmpty()) return null
        var dernier = -1
        var quand = Long.MIN_VALUE
        episodes.forEachIndexed { i, ep ->
            val p = progression(ep)
            // En cas d'égalité d'heure, le plus loin dans la série l'emporte.
            if (p != null && (estEntame(p) || estVu(p)) && p.lastUpdated >= quand) {
                quand = p.lastUpdated
                dernier = i
            }
        }
        if (dernier == -1) return episodes.first()
        if (!estVu(progression(episodes[dernier]))) return episodes[dernier]
        return episodes.getOrNull(dernier + 1) ?: episodes.first()
    }

    /**
     * Texte du bouton : REPRENDRE, REVOIR ou VISIONNER, avec la saison et l'épisode quand on les connaît.
     * [saison] : la saison de la fiche qui contient l'épisode (voir [saisonDe]) ; son numéro passe avant celui de
     * l'épisode, pour que le bouton dise la même chose que la case de la saison sur tous les comptes.
     */
    fun libelle(episode: PlaylistItem, p: PlaybackProgress?, saison: PlaylistItem? = null): String {
        val repere = repere(episode, saison)
        return when {
            estEntame(p) -> if (repere != null) "REPRENDRE $repere" else "REPRENDRE L'\u00C9PISODE EN COURS"
            estVu(p) -> if (repere != null) "REVOIR $repere" else "REVOIR LE PREMIER \u00C9PISODE"
            else -> if (repere != null) "VISIONNER $repere" else "VISIONNER LE PROCHAIN \u00C9PISODE"
        }
    }

    /**
     * Saison et numéro d'épisode en abrégé, ou null si l'un des deux numéros manque.
     * Numéro de saison : celui du nom de la saison (« Season 1 », « Saison 2 »), sinon son numéro, sinon celui de
     * l'épisode. Sur un compte Stalker, l'épisode porte le numéro de sa CATÉGORIE (vu le 07/12/2026 : « VISIONNER
     * S110:É1 » sur la Saison 1) ; ce numéro n'est pas corrigé sur l'épisode, car il entre dans l'identifiant de
     * progression : seul l'affichage le remplace.
     */
    fun repere(episode: PlaylistItem, saison: PlaylistItem? = null): String? {
        val s = numeroSaison(saison)
            ?: (episode.seasonNumber ?: TitresMedia.parseSeasonNumber(episode.title, episode.group, episode.id))?.trim()?.toIntOrNull()
        val e = TitresMedia.parseEpisodeNumber(episode.title).trim().toIntOrNull()
        return if (s != null && e != null) "S$s:\u00C9$e" else null
    }

    /** La saison de la fiche qui contient cet épisode (même identifiant ou même adresse), ou null. */
    fun saisonDe(episode: PlaylistItem, saisons: List<PlaylistItem>, episodes: Map<String, List<PlaylistItem>>): PlaylistItem? =
        saisons.firstOrNull { s -> episodes[s.title]?.any { it.id == episode.id || it.url == episode.url } == true }

    private fun numeroSaison(saison: PlaylistItem?): Int? {
        if (saison == null) return null
        return TitresMedia.parseSeasonNumber(saison.title)?.trim()?.toIntOrNull()
            ?: saison.seasonNumber?.trim()?.toIntOrNull()
    }
}
