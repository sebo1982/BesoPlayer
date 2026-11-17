package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaybackProgress
import com.example.besoplayer.data.model.PlaylistItem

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

    /** Les épisodes dans l'ordre de visionnage : saisons de la plus ancienne à la plus récente. */
    fun dansLOrdre(saisons: List<PlaylistItem>, episodes: Map<String, List<PlaylistItem>>): List<PlaylistItem> {
        val triees = saisons.sortedWith(compareBy<PlaylistItem> { TitresMedia.parseSeasonSortKey(it) }.thenBy { it.title })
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

    /** Texte du bouton : REPRENDRE, REVOIR ou VISIONNER, avec la saison et l'épisode quand on les connaît. */
    fun libelle(episode: PlaylistItem, p: PlaybackProgress?): String {
        val repere = repere(episode)
        return when {
            estEntame(p) -> if (repere != null) "REPRENDRE $repere" else "REPRENDRE L'\u00C9PISODE EN COURS"
            estVu(p) -> if (repere != null) "REVOIR $repere" else "REVOIR LE PREMIER \u00C9PISODE"
            else -> if (repere != null) "VISIONNER $repere" else "VISIONNER LE PROCHAIN \u00C9PISODE"
        }
    }

    /** Saison et numéro d'épisode en abrégé, ou null si l'un des deux numéros manque. */
    fun repere(episode: PlaylistItem): String? {
        val s = (episode.seasonNumber ?: TitresMedia.parseSeasonNumber(episode.title, episode.group, episode.id))?.trim()?.toIntOrNull()
        val e = TitresMedia.parseEpisodeNumber(episode.title).trim().toIntOrNull()
        return if (s != null && e != null) "S$s:\u00C9$e" else null
    }
}
