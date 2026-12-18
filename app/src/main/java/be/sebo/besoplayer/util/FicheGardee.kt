package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem

/**
 * Saisons et épisodes d'une fiche de série : une nouvelle réponse ne les efface jamais (17/12/2026).
 *
 * sebo1982 : « lorsque je regarde une série et que l'épisode se termine, nous revenons sur la vignette. Le problème
 * est que la vignette oublie la liste des épisodes et des saisons ». À la fin d'un épisode, la fiche se rouvre et
 * redemande tout au fournisseur. Deux choses pouvaient la laisser vide :
 * - Android à court de mémoire pendant l'épisode : l'appli vide alors la mémoire des fiches (clearMemoryCaches), et
 *   la fiche rouverte n'a plus rien à montrer tant que le fournisseur n'a pas répondu ;
 * - le fournisseur qui répond vide ou en erreur juste après la vidéo (portail Stalker qui ne reconnaît plus la
 *   session : « Authorization failed. » lu comme une liste vide ; serveur qui compte encore la connexion de la vidéo).
 *   Une réponse sans épisodes remplaçait alors les saisons et les épisodes déjà reçus.
 * Même règle que les listes depuis la 1.0.18 (util/ListesGardees) : une réponse vide ne remplace jamais ce qu'on a.
 */
object FicheGardee {

    /** Saisons, épisodes rangés par titre de saison, et roue de chargement (épisodes encore attendus). */
    data class Contenu(
        val saisons: List<PlaylistItem>,
        val episodes: Map<String, List<PlaylistItem>>,
        val enChargement: Boolean
    )

    /** [gardes] : saisons ou épisodes repris de l'ancien contenu (à noter au journal). */
    data class Fusion(val contenu: Contenu, val gardes: Boolean)

    fun nombreEpisodes(episodes: Map<String, List<PlaylistItem>>?): Int = episodes?.values?.sumOf { it.size } ?: 0

    /**
     * Le contenu à montrer, entre l'ancien (fiche déjà connue) et celui qui vient d'arriver :
     * - reçu avec des épisodes : le reçu, mais une de ses saisons arrivée vide garde ses anciens épisodes ;
     * - reçu sans aucun épisode (réponse vide, erreur, « Saison 1 » mise faute de saisons, aperçu Enigma qui ne lit
     *   que les saisons) alors que l'ancien en avait : les saisons et les épisodes de l'ancien, sans roue ;
     * - ni l'un ni l'autre n'a d'épisodes : les saisons reçues, sinon les anciennes.
     */
    fun fusionner(ancien: Contenu?, recu: Contenu): Fusion {
        if (ancien == null) return Fusion(recu, false)
        if (nombreEpisodes(recu.episodes) > 0) {
            val saisonsRecues = recu.saisons.map { it.title }.toSet()
            val repris = ancien.episodes.filter { (saison, eps) ->
                eps.isNotEmpty() && recu.episodes[saison].isNullOrEmpty() && saison in saisonsRecues
            }
            if (repris.isEmpty()) return Fusion(recu, false)
            return Fusion(recu.copy(episodes = recu.episodes + repris), true)
        }
        if (nombreEpisodes(ancien.episodes) > 0) {
            return Fusion(Contenu(ancien.saisons, ancien.episodes, enChargement = false), true)
        }
        if (recu.saisons.isEmpty() && ancien.saisons.isNotEmpty()) {
            return Fusion(recu.copy(saisons = ancien.saisons), true)
        }
        return Fusion(recu, false)
    }
}
