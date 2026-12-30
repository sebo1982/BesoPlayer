package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem

/**
 * Recherche sur TOUS les comptes actifs, par l'index enregistré sur l'appareil (29/11/2026).
 *
 * Règle de sebo1982 (29/11/2026) : « La recherche doit montrer les résultats de tous les comptes actifs ».
 * Avant, la recherche d'une section chargeait en mémoire, à CHAQUE lettre, la liste complète de chaque compte absent
 * de la mémoire (3 places par type sur la télé, 8 comptes) : le 29/11 à 20:25, sur la Bravia, la mémoire de l'appli
 * a pris 90 Mo en une minute, Android a manqué de mémoire et a fermé BesoPlayer. Désormais :
 *  - le titre se cherche dans l'index (table playlist_items et son index plein texte), pour tous les comptes actifs ;
 *  - pour les films et les séries, TheMovieDB donne les numéros des œuvres qui répondent (plusieurs, pas seulement
 *    la première), cherchés ensuite dans l'index : un titre se retrouve quel que soit son nom dans la liste ;
 *  - aucune liste complète n'est chargée pour chercher.
 * Un numéro TheMovieDB n'est unique que dans son type : le film 603 et la série 603 sont deux œuvres différentes.
 * Les numéros de films se cherchent donc dans les films, ceux des séries dans les séries.
 */
object RechercheComptes {

    /** Type d'index des listes M3U : chaînes, films et séries mêlés, triés ensuite par [garderPourSection]. */
    const val TYPE_M3U = "m3u"

    /** Tous les types de l'index, pour la recherche générale. */
    val TOUS_LES_TYPES = listOf("live", "vod", "series", TYPE_M3U, "radio", "ALL")

    /** Longueur minimale d'une recherche envoyée à TheMovieDB (une ou deux lettres ne désignent rien). */
    const val LETTRES_MIN_TMDB = 3

    /** Nombre de numéros TheMovieDB gardés par recherche. */
    const val NUMEROS_MAX = 8

    /** Types de l'index à interroger pour une section : le sien et celui des listes M3U. */
    fun typesIndex(section: String): List<String> = listOf(section, TYPE_M3U).distinct()

    /**
     * Un résultat de l'index a-t-il sa place dans la section ? Les comptes Xtream, Stalker et Enigma rangent leurs
     * titres par type ; les listes M3U mêlent tout, on les trie par la nature du titre.
     */
    fun garderPourSection(
        typeIndex: String,
        section: String,
        estFilm: Boolean,
        estSerie: Boolean,
        estRadio: Boolean
    ): Boolean = if (typeIndex != TYPE_M3U) {
        typeIndex == section
    } else when (section) {
        "vod" -> estFilm
        "series" -> estSerie
        "live" -> !estFilm && !estSerie && !estRadio
        else -> true
    }

    /** Faut-il demander à TheMovieDB ? Au moins [LETTRES_MIN_TMDB] lettres, et pas un numéro tapé directement. */
    fun interrogerTmdb(requete: String): Boolean {
        val t = requete.trim()
        return t.length >= LETTRES_MIN_TMDB && !t.all { it.isDigit() }
    }

    /** Un numéro tapé directement (que des chiffres) est pris tel quel comme numéro TheMovieDB. */
    fun numeroTape(requete: String): String? {
        val t = requete.trim()
        return if (t.isNotEmpty() && t.all { it.isDigit() } && t != "0") t else null
    }

    /**
     * Numéros à chercher dans l'index : sans vide ni « 0 », chacun aussi sous la forme « 603.0 » que certains
     * fournisseurs écrivent (nombre décimal), sans doublon.
     */
    fun numerosPourIndex(numeros: List<String>): List<String> =
        numeros.asSequence()
            .map { it.trim().removeSuffix(".0") }
            .filter { it.isNotEmpty() && it != "0" }
            .distinct()
            .flatMap { sequenceOf(it, "$it.0") }
            .toList()

    /**
     * Résultats réunis : ceux trouvés par leur numéro TheMovieDB d'abord (la bonne œuvre, sur tous les comptes),
     * puis ceux trouvés par le titre ; sans doublon, [max] au plus.
     */
    fun fusionner(parNumero: List<PlaylistItem>, parTitre: List<PlaylistItem>, max: Int = 500): List<PlaylistItem> =
        (parNumero.asSequence() + parTitre.asSequence())
            .distinctBy { it.id }
            .take(max)
            .toList()

    /**
     * Préchargement des listes complètes d'un compte à l'ouverture de l'appli et à chaque changement de compte en base.
     * Télé : jamais pour les autres comptes (le compte affiché se charge déjà à part, à son ouverture) ; avant le
     * 29/11/2026, les 8 comptes étaient relus l'un après l'autre (6 minutes de calcul sur la Bravia pendant la vidéo)
     * et 5 étaient jetés aussitôt, la mémoire n'en gardant que 3. Téléphone : une seule fois par compte et par
     * session ; avant, le tour recommençait pour tout compte sorti de la mémoire, à chaque mise à jour d'un compte.
     */
    fun aPrecharger(estTele: Boolean, compteId: Long, dejaPrecharges: Set<Long>): Boolean =
        !estTele && compteId !in dejaPrecharges

    /**
     * Faut-il réenregistrer une liste M3U dans l'index ? Seulement si elle a changé. Relue depuis le disque sans
     * changement, elle était réenregistrée en entier à chaque ouverture du compte (effacement puis réécriture de
     * toutes ses lignes) ; on la compare au nombre de lignes déjà dans l'index pour ce compte.
     */
    fun reindexerM3u(dejaDansIndex: Int, tailleListe: Int): Boolean = dejaDansIndex != tailleListe

    /** Délai entre deux indexations d'un serveur Enigma (comme les listes Xtream et Stalker : 24 h). */
    const val DELAI_INDEX_ENIGMA_MS = 24 * 60 * 60 * 1000L

    /**
     * Faut-il ranger de nouveau un serveur Enigma (enigma2.php) dans l'index (30/12/2026) ? Ces comptes se parcourent
     * par dossiers et n'ont pas de liste complète sur l'appareil : avant, rien n'était jamais rangé dans l'index et la
     * recherche ne trouvait aucun de leurs titres. Oui si l'index n'a rien pour ce compte et ce type, ou si la dernière
     * indexation date de plus de [DELAI_INDEX_ENIGMA_MS] (ou d'une date future : horloge changée).
     */
    fun indexerEnigma(dejaDansIndex: Int, derniere: Long, maintenant: Long): Boolean =
        dejaDansIndex <= 0 || derniere <= 0L || derniere > maintenant || maintenant - derniere >= DELAI_INDEX_ENIGMA_MS

    /** Part des titres numérotés, pour la boîte noire : « 73 % ». */
    fun part(avecNumero: Int, total: Int): String =
        if (total <= 0) "0 %" else "${(avecNumero * 100L + total / 2) / total} %"
}
