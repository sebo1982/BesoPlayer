package be.sebo.besoplayer.util

import java.io.IOException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Listes gardées quand un serveur répond vide (règle de SÉBASTIEN, 14/12/2026) : une liste vide ne remplace jamais
 * une liste pleine, nouvelle demande 30 min plus tard, « Actualiser » redemande sans rien effacer.
 */
class ListesGardeesTest {

    private val min = 60_000L
    private val h = 60 * min
    private val t0 = 1_765_700_000_000L

    /** Une copie gardée comme sur l'appareil, et un serveur simulé qui compte ses demandes. */
    private class Banc(var copie: List<String>? = null, var dateCopie: Long? = null) {
        val registre = ListesGardees.Registre()
        var demandes = 0
        var reponse: () -> List<String> = { emptyList() }
        var maintenant = 0L

        suspend fun lire(garder: Boolean = true, compte: String = "pure") = ListesGardees.lire(
            copie = "dossiers_live",
            compte = compte,
            registre = registre,
            garderAncienne = garder,
            dateCopie = { dateCopie },
            lireCopie = { copie },
            telecharger = { demandes++; reponse() },
            enregistrer = { copie = it; dateCopie = maintenant },
            maintenant = { maintenant }
        )
    }

    private fun banc(copie: List<String>?, age: Long?): Banc =
        Banc(copie, age?.let { t0 - it }).apply { maintenant = t0 }

    @Test
    fun `une réponse vide ne remplace pas des dossiers déjà reçus`() = runBlocking {
        // Cas du 14/12 : dossiers du matin, puis un portail qui répond « 200 OK » sans rien
        val b = banc(listOf("France", "Sport"), 25 * h)
        val l = b.lire()
        assertEquals(listOf("France", "Sport"), l.liste)
        assertEquals(t0 - 25 * h, l.gardeeDu)
        assertEquals(1, b.demandes)
        assertEquals(listOf("France", "Sport"), b.copie)
        assertEquals(t0 - 25 * h, b.dateCopie)
    }

    @Test
    fun `une liste non vide remplace l'ancienne`() = runBlocking {
        val b = banc(listOf("France"), 25 * h)
        b.reponse = { listOf("France", "Belgique") }
        val l = b.lire()
        assertEquals(listOf("France", "Belgique"), l.liste)
        assertNull(l.gardeeDu)
        assertEquals(listOf("France", "Belgique"), b.copie)
        assertEquals(t0, b.dateCopie)
    }

    @Test
    fun `une copie de moins de 24 h sert sans redemander`() = runBlocking {
        val b = banc(listOf("France"), 23 * h)
        assertEquals(listOf("France"), b.lire().liste)
        assertEquals(0, b.demandes)
    }

    @Test
    fun `une copie vide écrite avant la 1_0_18 est redemandée`() = runBlocking {
        val b = banc(emptyList(), 1 * h)
        b.reponse = { listOf("France") }
        assertEquals(listOf("France"), b.lire().liste)
        assertEquals(1, b.demandes)
    }

    @Test
    fun `une réponse vide est redemandée 30 min plus tard, pas avant`() = runBlocking {
        val b = banc(listOf("France"), 25 * h)
        b.lire()
        b.maintenant = t0 + 29 * min
        val pendant = b.lire()
        assertEquals(1, b.demandes)
        assertEquals(listOf("France"), pendant.liste)
        assertEquals(t0 - 25 * h, pendant.gardeeDu)
        b.maintenant = t0 + 30 * min
        b.reponse = { listOf("France", "Sport") }
        assertEquals(listOf("France", "Sport"), b.lire().liste)
        assertEquals(2, b.demandes)
    }

    @Test
    fun `sans ancienne liste une réponse vide rend une liste vide, redemandée 30 min plus tard`() = runBlocking {
        val b = banc(null, null)
        val l = b.lire()
        assertTrue(l.liste.isEmpty())
        assertNull(l.gardeeDu)
        assertNull(b.copie)
        b.maintenant = t0 + 10 * min
        b.lire()
        assertEquals(1, b.demandes)
        b.maintenant = t0 + 31 * min
        b.lire()
        assertEquals(2, b.demandes)
    }

    @Test
    fun `Actualiser redemande une copie fraîche sans l'effacer`() = runBlocking {
        val b = banc(listOf("France"), 1 * h)
        b.registre.actualiser("pure", t0)
        b.maintenant = t0 + 1_000
        val l = b.lire()
        assertEquals(1, b.demandes)
        assertEquals(listOf("France"), l.liste)
        assertEquals(listOf("France"), b.copie)
    }

    @Test
    fun `Actualiser efface l'attente de 30 min du compte, pas celle des autres`() {
        val r = ListesGardees.Registre()
        r.noterVide("a", "pure", t0)
        r.noterVide("b", "king", t0)
        r.actualiser("pure", t0 + min)
        assertNull(r.dernierVide("a"))
        assertEquals(t0, r.dernierVide("b"))
        assertEquals(t0 + min, r.actualiseLe("pure"))
        assertEquals(0L, r.actualiseLe("king"))
    }

    @Test
    fun `une copie écrite après Actualiser sert de nouveau sans redemander`() = runBlocking {
        val b = banc(listOf("France"), 25 * h)
        b.registre.actualiser("pure", t0 - 1_000)
        b.reponse = { listOf("France", "Sport") }
        b.lire()
        b.maintenant = t0 + 5 * min
        b.lire()
        assertEquals(1, b.demandes)
    }

    @Test
    fun `pour l'index une réponse vide rend une liste vide sans toucher à la copie`() = runBlocking {
        val b = banc(listOf("France"), 25 * h)
        val l = b.lire(garder = false)
        assertTrue(l.liste.isEmpty())
        assertNull(l.gardeeDu)
        assertEquals(listOf("France"), b.copie)
    }

    @Test
    fun `une erreur laisse la copie intacte et la montre avec l'erreur`() = runBlocking {
        val b = banc(listOf("France"), 25 * h)
        val panne = IOException("délai dépassé")
        b.reponse = { throw panne }
        val l = b.lire()
        assertEquals(listOf("France"), l.liste)
        assertEquals(t0 - 25 * h, l.gardeeDu)
        assertSame(panne, l.erreur)
        assertEquals(listOf("France"), b.copie)
        // Pas d'attente de 30 min après une erreur : l'écran suivant redemande
        b.lire()
        assertEquals(2, b.demandes)
    }

    @Test
    fun `une erreur remonte pour l'index ou sans ancienne liste`() = runBlocking {
        val avecCopie = banc(listOf("France"), 25 * h)
        avecCopie.reponse = { throw IOException("refus") }
        try { avecCopie.lire(garder = false); fail("l'erreur devait remonter") } catch (e: IOException) { }
        val sansCopie = banc(null, null)
        sansCopie.reponse = { throw IOException("refus") }
        try { sansCopie.lire(); fail("l'erreur devait remonter") } catch (e: IOException) { }
    }

    @Test
    fun `une annulation n'est jamais remplacée par l'ancienne copie`() = runBlocking {
        val b = banc(listOf("France"), 25 * h)
        b.reponse = { throw CancellationException("vidéo lancée") }
        try { b.lire(); fail("l'annulation devait remonter") } catch (e: CancellationException) { }
    }

    @Test
    fun `choix et délais`() {
        assertEquals(ListesGardees.Choix.NOUVELLE, ListesGardees.choisir(3, 0))
        assertEquals(ListesGardees.Choix.ANCIENNE, ListesGardees.choisir(0, 12))
        assertEquals(ListesGardees.Choix.VIDE, ListesGardees.choisir(0, 0))
        assertTrue(ListesGardees.peutRedemander(null, t0))
        assertFalse(ListesGardees.peutRedemander(t0, t0 + 29 * min))
        assertTrue(ListesGardees.peutRedemander(t0, t0 + 30 * min))
        // Horloge revenue en arrière (télé remise à l'heure) : la liste n'est pas bloquée
        assertTrue(ListesGardees.peutRedemander(t0, t0 - h))
        assertTrue(ListesGardees.copieFraiche(t0 - 23 * h, t0))
        assertFalse(ListesGardees.copieFraiche(t0 - 24 * h, t0))
        assertFalse(ListesGardees.copieFraiche(t0 - h, t0, actualiseLe = t0 - min))
    }

    @Test
    fun `le message dit ce qui est gardé et pourquoi`() {
        val utc = TimeZone.getTimeZone("UTC")
        val matin = ZonedDateTime.of(2026, 12, 14, 9, 30, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val dossiers = ListesGardees.Quoi.DOSSIERS
        assertEquals(
            "[pure] Le portail ne reconnaît pas cette box : dossiers du 14/12 à 09:30 gardés",
            ListesGardees.message("pure", dossiers, matin, "Le portail ne reconnaît pas cette box", utc)
        )
        assertEquals("[pure] Réponse vide du serveur : dossiers du 14/12 à 09:30 gardés", ListesGardees.message("pure", dossiers, matin, null, utc))
        assertEquals("[pure] Le portail ne reconnaît pas cette box : aucun dossier reçu", ListesGardees.message("pure", dossiers, null, "Le portail ne reconnaît pas cette box"))
        assertEquals("[pure] Aucun dossier reçu du serveur", ListesGardees.message("pure", dossiers, null, null))
        assertEquals("[king] Aucune chaîne reçue du serveur", ListesGardees.message("king", ListesGardees.Quoi.CHAINES, null, " "))
        assertEquals(
            "[king] Le serveur ne répond pas : séries du 14/12 à 09:30 gardées",
            ListesGardees.message("king", ListesGardees.Quoi.SERIES, matin, "Le serveur ne répond pas.", utc)
        )
        assertEquals(ListesGardees.Quoi.CHAINES, ListesGardees.quoiPourType("live"))
        assertEquals(ListesGardees.Quoi.FILMS, ListesGardees.quoiPourType("vod"))
        assertEquals(ListesGardees.Quoi.SERIES, ListesGardees.quoiPourType("series"))
    }
}
