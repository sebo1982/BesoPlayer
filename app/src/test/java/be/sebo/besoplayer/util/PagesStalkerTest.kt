package be.sebo.besoplayer.util

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Listes Stalker lues en entier (07/12/2026) : avant, 100 pages de 14 au plus, soit 1 400 titres par liste.
 */
class PagesStalkerTest {

    private val sansPause: suspend (Long) -> Unit = {}

    @Test
    fun `la taille de page annoncée par le portail passe avant celle supposée`() {
        assertEquals(20, PagesStalker.parPage(annonce = 20, premierePage = 14))
        assertEquals(10, PagesStalker.parPage(annonce = 0, premierePage = 10))
        assertEquals(14, PagesStalker.parPage(annonce = 0, premierePage = 0))
    }

    @Test
    fun `plus de 100 pages sont lues`() {
        // 41 308 films en pages de 14 : 2 951 pages, là où l'appli s'arrêtait à 100
        assertEquals(2951, PagesStalker.nombrePages(41_308, 14))
        assertEquals(1, PagesStalker.nombrePages(14, 14))
        assertEquals(2, PagesStalker.nombrePages(15, 14))
        // Le portail n'annonce rien : la 1re page seule, comme avant
        assertEquals(1, PagesStalker.nombrePages(0, 14))
    }

    @Test
    fun `le plafond de sécurité arrête la lecture`() {
        assertEquals(PagesStalker.TITRES_MAX / 10, PagesStalker.nombrePages(5_000_000, 10))
        assertEquals(PagesStalker.TITRES_MAX, PagesStalker.attendus(5_000_000))
    }

    @Test
    fun `toutes les pages arrivent dans l'ordre, sans en perdre`() = runBlocking {
        val lues = PagesStalker.pagesSuivantes(250, pause = sansPause) { p -> listOf("p$p-a", "p$p-b") }
        assertEquals(249 * 2, lues.size)
        assertEquals("p2-a", lues.first())
        assertEquals("p250-b", lues.last())
        assertEquals((2..250).flatMap { listOf("p$it-a", "p$it-b") }, lues)
    }

    @Test
    fun `jamais plus de 3 pages demandées en même temps`() = runBlocking {
        val enCours = AtomicInteger(0)
        val maximum = AtomicInteger(0)
        PagesStalker.pagesSuivantes(60, pause = sansPause) { p ->
            val n = enCours.incrementAndGet()
            maximum.accumulateAndGet(n) { a, b -> maxOf(a, b) }
            kotlinx.coroutines.delay(2)
            enCours.decrementAndGet()
            listOf(p)
        }
        assertTrue("au plus 3 à la fois, vu ${maximum.get()}", maximum.get() <= 3)
    }

    @Test
    fun `une page en erreur passagère est redemandée`() = runBlocking {
        val essais = AtomicInteger(0)
        val pauses = mutableListOf<Long>()
        val lues = PagesStalker.pagesSuivantes(3, pause = { pauses.add(it) }) { p ->
            if (p == 2 && essais.incrementAndGet() < 3) throw java.io.IOException("délai dépassé")
            listOf(p)
        }
        assertEquals(listOf(2, 3), lues)
        assertEquals(3, essais.get())
        assertEquals(listOf(2_000L, 5_000L), pauses)
    }

    @Test
    fun `une page qui échoue 3 fois fait échouer la liste entière`() = runBlocking {
        val essais = AtomicInteger(0)
        try {
            PagesStalker.pagesSuivantes(5, pause = sansPause) { p ->
                if (p == 4) {
                    essais.incrementAndGet()
                    throw java.io.IOException("HTTP 503")
                }
                listOf(p)
            }
            fail("la liste aurait dû échouer")
        } catch (e: java.io.IOException) {
            assertEquals("HTTP 503", e.message)
        }
        assertEquals(PagesStalker.ESSAIS, essais.get())
    }

    @Test
    fun `une annulation n'est pas redemandée`() = runBlocking {
        val essais = AtomicInteger(0)
        try {
            PagesStalker.avecEssais<Int>(2, pause = sansPause) { _ ->
                essais.incrementAndGet()
                throw CancellationException("Une vidéo démarre")
            }
            fail("l'annulation aurait dû passer")
        } catch (e: CancellationException) {
            // attendu
        }
        assertEquals(1, essais.get())
    }

    @Test
    fun `une liste à qui il manque plus de 20 pour cent est refusée`() {
        assertTrue(PagesStalker.complete(recus = 41_308, total = 41_308))
        assertTrue(PagesStalker.complete(recus = 800, total = 1_000))
        assertFalse(PagesStalker.complete(recus = 799, total = 1_000))
        assertFalse(PagesStalker.complete(recus = 1_400, total = 41_308))
        // Sans total annoncé, rien à comparer
        assertTrue(PagesStalker.complete(recus = 14, total = 0))
        // Au-delà du plafond, on compare au plafond
        assertTrue(PagesStalker.complete(recus = PagesStalker.TITRES_MAX, total = 5_000_000))
        assertEquals("Liste incomplète : 1400 titres reçus sur 41308 annoncés", PagesStalker.messageIncomplete(1_400, 41_308))
    }
}
