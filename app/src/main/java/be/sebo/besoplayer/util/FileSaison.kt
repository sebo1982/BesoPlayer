package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem

/**
 * File des épisodes d'une saison, celle qui sert à « épisode suivant » (24/11/2026).
 *
 * Avant : la file était reconstruite à partir de la fiche de l'ÉPISODE. Pour Xtream, Stalker et les listes M3U,
 * un épisode se lit comme un film : sa fiche n'a aucune saison, et la file ne contenait que l'épisode lancé.
 * Une vidéo envoyée du téléphone arrivait donc sur la télé avec une file d'un seul épisode, et la télé
 * s'arrêtait à la fin, sans épisode suivant (signalé par Sébastien le 24/11/2026).
 *
 * Maintenant :
 *  - la saison se cherche d'abord dans les fiches que l'appareil a déjà (fiche ouverte, aperçu, fiches gardées),
 *    sans aucune demande au fournisseur ;
 *  - un même épisode se reconnaît à son identifiant, sinon à son adresse : l'identifiant d'un épisode porte le
 *    numéro du compte de l'appareil qui l'a créé, et l'import d'une sauvegarde recrée les comptes avec d'autres
 *    numéros (BackupRepository) ;
 *  - la file reçue du téléphone contient toujours l'épisode lancé sous son identifiant, sans doublon :
 *    « Suivant » cherche l'épisode en cours par son identifiant.
 */
object FileSaison {

    /** Même épisode : même identifiant, sinon même adresse (non vide). */
    fun memeEpisode(a: PlaylistItem, b: PlaylistItem): Boolean {
        if (a.id == b.id) return true
        // Un élément relu d'un texte (envoi du téléphone, sauvegarde) peut arriver sans adresse malgré le type
        val adresse: String? = a.url
        return !adresse.isNullOrBlank() && adresse == b.url
    }

    /** La saison d'une fiche (épisodes rangés par saison) qui contient cet épisode, sinon null. */
    fun saisonDe(item: PlaylistItem, episodes: Map<String, List<PlaylistItem>>): List<PlaylistItem>? =
        episodes.values.firstOrNull { saison -> saison.any { memeEpisode(it, item) } }

    /** La première saison qui contient cet épisode, dans des fiches données de la plus récente à la plus ancienne. */
    fun saisonDans(item: PlaylistItem, fiches: List<Map<String, List<PlaylistItem>>>): List<PlaylistItem>? {
        for (episodes in fiches) {
            saisonDe(item, episodes)?.let { return it }
        }
        return null
    }

    /**
     * De l'épisode lancé jusqu'à la fin de sa saison, dans l'ordre de la saison. L'épisode lancé prend la place
     * de son double (même adresse, autre identifiant). Épisode absent de la saison : lui seul.
     */
    fun aPartirDe(item: PlaylistItem, saison: List<PlaylistItem>): List<PlaylistItem> {
        val index = saison.indexOfFirst { memeEpisode(it, item) }
        if (index < 0) return listOf(item)
        val courant = if (saison[index].id == item.id) saison[index] else item
        val suite = saison.subList(index + 1, saison.size).filterNot { memeEpisode(it, item) }
        return (listOf(courant) + suite).distinctBy { it.id }
    }

    /**
     * File envoyée par le téléphone avec une vidéo. L'épisode lancé y figure sous son identifiant, et aucun épisode
     * n'y est deux fois. File vide, absente, ou sans l'épisode lancé (on ne saurait pas où il s'y place) : la vidéo
     * seule, et la télé cherche elle-même la saison.
     */
    fun fileRecue(item: PlaylistItem, file: List<PlaylistItem>?): List<PlaylistItem> {
        // Un élément relu d'un texte peut arriver sans identifiant malgré le type : il est écarté
        val propre = file.orEmpty().filter { val id: String? = it.id; !id.isNullOrBlank() }
        val index = propre.indexOfFirst { memeEpisode(it, item) }
        if (index < 0) return listOf(item)
        val avecCourant = propre.mapIndexed { i, ep -> if (i == index) item else ep }
        // Les autres doubles de l'épisode lancé (même identifiant ou même adresse) sont retirés
        return avecCourant.filter { it === item || !memeEpisode(it, item) }.distinctBy { it.id }
    }

    /** Cette file permet-elle d'enchaîner ? Il faut l'épisode en cours et au moins un épisode après lui. */
    fun aUnSuivant(file: List<PlaylistItem>, idCourant: String): Boolean {
        val index = file.indexOfFirst { it.id == idCourant }
        return index >= 0 && index < file.size - 1
    }

    /**
     * Le compte d'un épisode venu peut-être d'un autre appareil. [parNumero], le compte qui porte son numéro ici,
     * est gardé s'il sert bien l'épisode ; sinon le premier compte qui le sert ; sinon aucun, pour ne jamais
     * interroger un serveur avec les numéros d'un autre appareil.
     */
    fun <C> comptePour(parNumero: C?, comptes: List<C>, sert: (C) -> Boolean): C? {
        if (parNumero != null && sert(parNumero)) return parNumero
        return comptes.firstOrNull { sert(it) }
    }
}
