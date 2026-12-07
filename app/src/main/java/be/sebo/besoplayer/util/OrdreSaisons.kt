package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem

/**
 * Ordre des saisons d'une série (07/12/2026, Sébastien : « mettre les saisons dans l'ordre en commençant par la
 * dernière en 1er » ; « j'ai encore eu un mélange de saisons, mais je ne sais plus sur laquelle »).
 *
 * Le tri voulait déjà la plus récente d'abord, par le numéro de la saison (TitresMedia.parseSeasonSortKey). Cause du
 * mélange, lue dans le code : sur les comptes Stalker, la fiche donnait à chaque saison le numéro de la CATÉGORIE de
 * la série (la fin de son identifiant, le même pour toutes les saisons). Toutes à égalité, le tri retombait sur
 * l'ordre alphabétique des noms : « Season 9 » … « Season 2 », « Season 10 », « Season 1 ». Le prochain épisode
 * suivait le même ordre à l'envers : après la saison 1 venait la saison 10.
 *
 * Ici : le numéro de la saison, puis, à égalité, celui de son nom (« Season 10 » = 10), puis le nom dans l'ordre
 * naturel (les nombres comparés comme des nombres). Fonctions pures, testées dans OrdreSaisonsTest.
 */
object OrdreSaisons {

    private val REGEX_NOMBRE = Regex("\\d{1,3}")
    private val REGEX_MORCEAUX = Regex("\\d+|\\D+")

    /** Le numéro lu dans le nom d'une saison : « Season 10 » = 10, « S02 » = 2, « Partie 3 » = 3, sinon null. */
    fun numeroDuNom(titre: String): Int? =
        TitresMedia.parseSeasonNumber(titre)?.toIntOrNull() ?: REGEX_NOMBRE.find(titre)?.value?.toIntOrNull()

    /** Ordre naturel des noms : « Partie 2 » avant « Partie 10 », sans tenir compte des majuscules. */
    val nomNaturel: Comparator<String> = Comparator { a, b ->
        val ma = REGEX_MORCEAUX.findAll(a.lowercase()).map { it.value }.toList()
        val mb = REGEX_MORCEAUX.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(ma.size, mb.size)) {
            val x = ma[i]
            val y = mb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                val nx = x.trimStart('0')
                val ny = y.trimStart('0')
                if (nx.length != ny.length) nx.length - ny.length else nx.compareTo(ny)
            } else x.compareTo(y)
            if (c != 0) return@Comparator c
        }
        ma.size - mb.size
    }

    /** De la plus récente à la plus ancienne : fiche des séries et listes de saisons. */
    val plusRecenteDabord: Comparator<PlaylistItem> =
        compareByDescending<PlaylistItem> { TitresMedia.parseSeasonSortKey(it) }
            .thenByDescending { numeroDuNom(it.title) ?: -1 }
            .thenDescending(Comparator { a, b -> nomNaturel.compare(a.title, b.title) })

    /** De la plus ancienne à la plus récente : l'ordre de visionnage (prochain épisode, marquer vu). */
    val plusAncienneDabord: Comparator<PlaylistItem> = plusRecenteDabord.reversed()
}
