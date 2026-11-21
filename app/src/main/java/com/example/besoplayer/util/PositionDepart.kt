package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaylistItem

/**
 * Position de départ d'une lecture reçue d'un autre appareil (BesoLink) ou relancée après une erreur.
 *
 * Un direct ne se navigue pas. Le lecteur (Media3 1.9.4, ProgressiveMediaPeriod.selectTracks puis seekToUs)
 * ramène toute position à 0 sur un tel flux, mais il coupe d'abord la connexion déjà ouverte pour en rouvrir
 * une neuve. Mesuré le 20/11/2026 sur la Bravia : deux connexions chez le fournisseur à chaque envoi depuis
 * le téléphone (qui transmet sa position même pour une chaîne), une seule au changement de chaîne à la
 * télécommande. Beaucoup de fournisseurs IPTV n'acceptent qu'une connexion à la fois.
 *
 * La position n'est donc gardée que là où elle a un sens : film, épisode, série, replay.
 */
object PositionDepart {

    // Adresses de rattrapage fabriquées par Rattrapage (Stalker, Xtream, flussonic, modes shift et timeshift)
    private val MARQUES_REPLAY = listOf("|archive|", "/timeshift/", "timeshift_abs-", "timeshift_rel-", "?utc=", "&utc=")

    /** Replay lancé depuis le guide (titre « [Replay] … », voir PlayerViewModel.playChannel) ou adresse de rattrapage. */
    fun estReplay(item: PlaylistItem): Boolean =
        item.title.startsWith("[Replay]") || MARQUES_REPLAY.any { item.url.contains(it, ignoreCase = true) }

    /** Vrai si une position de lecture a un sens pour cet élément (film, épisode, série, replay). */
    fun garderPosition(item: PlaylistItem): Boolean =
        TitresMedia.isMovieItem(item) || TitresMedia.isSeriesItem(item) || TitresMedia.isEpisode(item) || estReplay(item)

    /** Position à demander au lecteur : celle reçue, ou 0 (le direct) pour une chaîne ou une radio en direct. */
    fun depart(item: PlaylistItem, position: Long): Long =
        if (position > 0 && garderPosition(item)) position else 0L

    /** Vrai si la télé peut avoir gardé sa propre progression pour cet élément (film, épisode ; pas un replay). */
    fun chercherProgressionTele(item: PlaylistItem): Boolean = garderPosition(item) && !estReplay(item)

    /** En dessous, le téléphone n'a pas vraiment regardé : il vient de lancer la vidéo pour l'envoyer. */
    const val DEBUT_TELEPHONE_MS = 120_000L

    /** Écart minimum pour reprendre à la position de la télé ; c'est aussi le seuil de reprise de la télé (playMediaDirectly). */
    const val ECART_MINIMUM_MS = 30_000L

    /**
     * Position de départ d'une vidéo envoyée par le téléphone, compte tenu de la progression gardée par la télé.
     *
     * 21/11/2026 : un épisode lancé sur le téléphone puis envoyé repartait du début, alors que la télé l'avait
     * laissé vers 37 min : le téléphone envoie la position de son propre lecteur (castToBesoLink).
     * La télé reprend donc sa propre position quand le téléphone en est encore aux deux premières minutes,
     * qu'elle-même était nettement plus loin, et qu'elle n'avait pas fini la vidéo (vu à 90 %, comme les listes
     * et le prochain épisode). Sinon, la position du téléphone est gardée.
     */
    fun avecProgressionTele(positionTelephone: Long, positionTele: Long?, dureeTele: Long?): Long {
        if (positionTele == null || dureeTele == null || dureeTele <= 0) return positionTelephone
        if (positionTelephone >= DEBUT_TELEPHONE_MS) return positionTelephone
        if (positionTele <= positionTelephone + ECART_MINIMUM_MS) return positionTelephone
        if (positionTele >= dureeTele * ProchainEpisode.SEUIL_VU) return positionTelephone
        return positionTele
    }

    /** Position lisible à l'écran : « 37:12 » ou « 1:05:09 ». */
    fun libelle(positionMs: Long): String {
        val s = (positionMs / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, sec)
        else String.format(java.util.Locale.ROOT, "%d:%02d", m, sec)
    }
}
