package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

/**
 * Date de fin d'un abonnement Stalker (07/12/2026) : lue seulement quand elle est sûre, et utilisée seulement si elle
 * est récente et passée (un compte en erreur dès le 1er refus ne doit jamais venir d'une date mal lue).
 */
class FinAbonnementTest {

    private val bxl = TimeZone.getTimeZone("Europe/Brussels")
    private val heure = 3_600_000L

    private fun instant(a: Int, m: Int, j: Int, h: Int = 0, mi: Int = 0, s: Int = 0, ms: Int = 0): Long =
        java.util.GregorianCalendar(bxl).apply {
            clear()
            set(a, m - 1, j, h, mi, s)
            set(java.util.Calendar.MILLISECOND, ms)
        }.timeInMillis

    @Test
    fun `la forme Stalker se lit, avec son heure`() {
        assertEquals(instant(2026, 12, 31, 23, 59), FinAbonnement.lire("December 31, 2026, 11:59 pm", bxl))
        assertEquals(instant(2026, 12, 5, 0, 0), FinAbonnement.lire("December 5, 2026, 12:00 AM", bxl))
    }

    @Test
    fun `les dates chiffrées se lisent, et une date sans heure vaut jusqu'à la fin du jour`() {
        assertEquals(instant(2026, 12, 5, 23, 59, 59), FinAbonnement.lire("2026-12-05 23:59:59", bxl))
        assertEquals(instant(2026, 12, 5, 23, 59, 59, 999), FinAbonnement.lire("2026-12-05", bxl))
        assertEquals(instant(2026, 12, 5, 23, 59, 59, 999), FinAbonnement.lire("05/12/2026", bxl))
        assertEquals(instant(2026, 12, 5, 23, 59, 59, 999), FinAbonnement.lire("05.12.2026", bxl))
    }

    @Test
    fun `un nombre se lit en secondes ou en millisecondes`() {
        assertEquals(1_796_000_000_000L, FinAbonnement.lire("1796000000", bxl))
        assertEquals(1_796_000_000_000L, FinAbonnement.lire("1796000000000", bxl))
    }

    @Test
    fun `une date douteuse ne se lit pas`() {
        listOf(
            null, "", " ", "null", "Unlimited", "0000-00-00 00:00:00", "0", "2026-13-45", "31/02/2026",
            "1899-01-01", "Décembre 2026", "2026-12-05 et plus"
        ).forEach { assertNull("« $it »", FinAbonnement.lire(it, bxl)) }
    }

    @Test
    fun `abonnement fini seulement si la date est sûre, récente et passée`() {
        val fin = instant(2026, 12, 5, 23, 59, 59)
        val maintenant = instant(2026, 12, 8, 0, 17)
        assertEquals(fin, FinAbonnement.finie("2026-12-05 23:59:59", lu = maintenant - heure, maintenant = maintenant, fuseau = bxl))
        // Pas encore passée
        assertNull(FinAbonnement.finie("2026-12-31 23:59:59", maintenant - heure, maintenant, bxl))
        // Lue il y a plus de 24 h : l'abonnement a pu être renouvelé depuis
        assertNull(FinAbonnement.finie("2026-12-05 23:59:59", maintenant - 25 * heure, maintenant, bxl))
        // Illisible
        assertNull(FinAbonnement.finie("Unlimited", maintenant, maintenant, bxl))
    }

    @Test
    fun `la raison donne la date de fin`() {
        assertEquals("Abonnement fini le 05/12/2026", FinAbonnement.raison(instant(2026, 12, 5, 23, 59, 59), bxl))
    }
}
