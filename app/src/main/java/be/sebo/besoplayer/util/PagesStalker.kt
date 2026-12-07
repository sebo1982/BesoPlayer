package be.sebo.besoplayer.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Lecture complète d'une liste Stalker, page par page (07/12/2026).
 *
 * Avant : au plus 100 pages, avec 14 titres par page supposés. Les 4 comptes Stalker de Sébastien avaient pile
 * 1 400 chaînes, 1 400 films et 1 400 séries : leurs listes étaient coupées, et la recherche ne voyait pas le reste.
 * Désormais :
 *  - la taille d'une page est celle que le portail annonce (« max_page_items »), sinon celle de la 1re page ;
 *  - toutes les pages annoncées sont lues, jusqu'à [TITRES_MAX] titres (plafond de sécurité pour la télé) ;
 *  - [EN_PARALLELE] pages à la fois, comme avant, pour ne pas inonder le portail ;
 *  - une page en erreur est redemandée ([ESSAIS] essais, pauses de 2 s puis 5 s) : sur des milliers de pages, une
 *    erreur passagère ne doit pas faire perdre toute la liste ;
 *  - une liste dont il manque plus de 20 % des titres annoncés est refusée : elle ne remplace pas l'ancienne.
 */
object PagesStalker {

    /** Taille d'une page d'un portail Stalker (Ministra) quand il ne l'annonce pas. */
    const val PAR_PAGE_DEFAUT = 14

    /** Plafond de sécurité par liste (chaînes, films ou séries d'un compte). */
    const val TITRES_MAX = 100_000

    /** Pages demandées en même temps. */
    const val EN_PARALLELE = 3

    /** Essais par page, le premier compris. */
    const val ESSAIS = 3

    /** Pauses avant le 2e puis le 3e essai d'une page. */
    val PAUSES_MS = longArrayOf(2_000L, 5_000L)

    /** Part minimale des titres annoncés pour accepter une liste. */
    const val PART_MINIMALE = 0.8

    /** Titres par page : celui annoncé par le portail, sinon la taille de la 1re page, sinon 14. */
    fun parPage(annonce: Int, premierePage: Int): Int = when {
        annonce > 0 -> annonce
        premierePage > 0 -> premierePage
        else -> PAR_PAGE_DEFAUT
    }

    /** Titres attendus : ceux annoncés, plafonnés à [TITRES_MAX]. */
    fun attendus(total: Int): Int = total.coerceIn(0, TITRES_MAX)

    /** Pages à lire pour [total] titres annoncés (1 si le portail n'annonce rien : la 1re page seule, comme avant). */
    fun nombrePages(total: Int, parPage: Int): Int {
        val titres = attendus(total)
        if (titres <= 0 || parPage <= 0) return 1
        return ((titres + parPage - 1) / parPage).coerceAtLeast(1)
    }

    /** La liste reçue est-elle assez complète pour remplacer l'ancienne ? Sans total annoncé, oui. */
    fun complete(recus: Int, total: Int): Boolean {
        val attendu = attendus(total)
        if (attendu <= 0) return true
        return recus.toLong() * 10 >= attendu.toLong() * (PART_MINIMALE * 10).toLong()
    }

    /** Message d'une liste trop incomplète, sans adresse ni identifiant. */
    fun messageIncomplete(recus: Int, total: Int): String =
        "Liste incomplète : $recus titres reçus sur ${attendus(total)} annoncés"

    /**
     * Lit les pages 2 à [nombrePages] (la 1re est déjà lue), [enParallele] à la fois, et rend leurs titres dans l'ordre
     * des pages. Chaque page a [ESSAIS] essais ; si l'un d'eux échoue encore au dernier, toute la lecture échoue.
     * Une annulation (une vidéo démarre sur la télé, l'appli se ferme) arrête tout, sans nouvel essai.
     */
    suspend fun <T> pagesSuivantes(
        nombrePages: Int,
        enParallele: Int = EN_PARALLELE,
        pause: suspend (Long) -> Unit = { delay(it) },
        lirePage: suspend (Int) -> List<T>
    ): List<T> {
        if (nombrePages < 2) return emptyList()
        val semaphore = Semaphore(enParallele.coerceAtLeast(1))
        val pages = coroutineScope {
            (2..nombrePages).map { p ->
                async { semaphore.withPermit { avecEssais(p, pause, lirePage) } }
            }.awaitAll()
        }
        return pages.flatten()
    }

    /** Une page, avec ses nouveaux essais. */
    suspend fun <T> avecEssais(
        page: Int,
        pause: suspend (Long) -> Unit = { delay(it) },
        lirePage: suspend (Int) -> List<T>
    ): List<T> {
        var derniere: Exception? = null
        for (essai in 0 until ESSAIS) {
            if (essai > 0) pause(PAUSES_MS[minOf(essai - 1, PAUSES_MS.size - 1)])
            try {
                return lirePage(page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                derniere = e
            }
        }
        throw derniere ?: IllegalStateException("Page $page illisible")
    }
}
