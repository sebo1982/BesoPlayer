package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.TexteTelecommande.Destination
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TexteTelecommandeTest {

    @Test
    fun champSelectionne_unSeulChemin_quelQueSoitLEcran() {
        // Le cas du 23/12/2026 : champ de recherche sélectionné, clavier de la télé fermé
        for (globale in listOf(true, false)) for (liste in listOf(true, false)) {
            assertEquals(Destination.CHAMP, TexteTelecommande.destination(true, globale, liste))
        }
    }

    @Test
    fun rechercheGlobale_curseurSurLesResultats_recoitQuandMemeLeTexte() {
        assertEquals(Destination.RECHERCHE_GLOBALE, TexteTelecommande.destination(false, true, false))
        // Ouverte par-dessus une liste : c'est elle qui cherche, la liste dessous ne se filtre pas
        assertEquals(Destination.RECHERCHE_GLOBALE, TexteTelecommande.destination(false, true, true))
    }

    @Test
    fun sansChamp_laListeSeFiltre_sinonDesTouches() {
        assertEquals(Destination.LISTE, TexteTelecommande.destination(false, false, true))
        assertEquals(Destination.TOUCHES, TexteTelecommande.destination(false, false, false))
    }

    @Test
    fun texteTape_revientTelQuel() {
        for (t in listOf("", "D", "Dune ", " Dune", "Été à l\u2019Élysée", "http://exemple.com:8080/get.php?a=b&c=d", "👨\u200D👩\u200D👧")) {
            assertEquals(t, TexteTelecommande.nettoyer(t))
        }
    }

    @Test
    fun texteColle_retoursALaLigne() {
        assertEquals("Dune", TexteTelecommande.nettoyer("Dune\n"))
        assertEquals("Dune", TexteTelecommande.nettoyer("\r\n  Dune  \r\n"))
        assertEquals("Dune Partie deux", TexteTelecommande.nettoyer("Dune\nPartie deux"))
        assertEquals("Dune Partie deux", TexteTelecommande.nettoyer("Dune \n\n\t Partie deux\n"))
        assertEquals("Dune Partie deux", TexteTelecommande.nettoyer("Dune\u2028Partie deux"))
        assertEquals("", TexteTelecommande.nettoyer("\n"))
        assertEquals("", TexteTelecommande.nettoyer(" \n "))
    }

    @Test
    fun texteColle_caracteresInvisibles() {
        assertEquals("Dune", TexteTelecommande.nettoyer("\uFEFFDu\u200Bne\u200E"))
        assertEquals("Dune : Partie deux", TexteTelecommande.nettoyer("Dune\u00A0: Partie deux"))
        // Un invisible après le retour à la ligne ne le cache pas
        assertEquals("Dune", TexteTelecommande.nettoyer("Dune\n\u200B"))
    }

    @Test
    fun texteColle_nettoyageStable_etLongueurBornee() {
        val colle = "\n Dune \n Partie\u00A0deux \n"
        val une = TexteTelecommande.nettoyer(colle)
        assertEquals(une, TexteTelecommande.nettoyer(une))
        assertEquals(TexteTelecommande.LONGUEUR_MAX, TexteTelecommande.nettoyer("a".repeat(50_000)).length)
        // Beaucoup de blancs sans retour à la ligne : reste rapide
        val debut = System.nanoTime()
        TexteTelecommande.nettoyer(" ".repeat(3_000) + "x")
        assertTrue((System.nanoTime() - debut) / 1_000_000 < 2_000)
    }

    // Comme dans BesoLinkManager : la portée est déjà sur le répartiteur réseau
    private fun portee() = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Test
    fun ordre_leDernierTexteArriveEnDernier_lesDepassesNePartentPas() = runBlocking {
        val ordre = OrdreTexte()
        val portee = portee()
        val recus = java.util.Collections.synchronizedList(mutableListOf<String>())
        val premierEnRoute = CompletableDeferred<Unit>()
        val taches = listOf("D", "Du", "Dun", "Dune").map { t ->
            ordre.lancer(portee) {
                if (t == "D") premierEnRoute.await()
                recus.add(t)
            }
        }
        premierEnRoute.complete(Unit)
        taches.forEach { it.join() }
        assertTrue("reçus : $recus", recus.last() == "Dune" && recus.size <= 2)
    }

    @Test
    fun ordre_leReseauNEstJamaisSurLeFilDeLEcran() = runBlocking {
        // Défaut du 23/12/2026, vu sur l'émulateur : « NetworkOnMainThreadException », plus aucun texte n'arrivait
        val ordre = OrdreTexte()
        val portee = portee()
        val filDeLEcran = Thread.currentThread()
        val fils = java.util.Collections.synchronizedList(mutableListOf<Thread>())
        val taches = (1..20).map { ordre.lancer(portee) { fils.add(Thread.currentThread()) } }
        taches.forEach { it.join() }
        assertTrue(fils.isNotEmpty())
        assertTrue(fils.none { it === filDeLEcran })
    }

    @Test
    fun ordre_unEnvoiEnErreurNeBloquePasLeSuivant() = runBlocking {
        val ordre = OrdreTexte()
        val muet = CoroutineScope(Dispatchers.IO + SupervisorJob() + CoroutineExceptionHandler { _, _ -> })
        ordre.lancer(muet) { throw java.io.IOException("télé éteinte") }.join()
        var parti = false
        ordre.lancer(muet) { parti = true }.join()
        assertTrue(parti)
    }

    @Test
    fun touche_laisseSonTourAuTexte_maisPasPlusQueLeDelai() = runBlocking {
        val ordre = OrdreTexte()
        val portee = portee()
        val recus = java.util.Collections.synchronizedList(mutableListOf<String>())
        val texte = ordre.lancer(portee) { delay(100); recus.add("texte") }
        ordre.laisserPasserTexte(1_500)
        recus.add("OK")
        texte.join()
        assertEquals(listOf("texte", "OK"), recus.toList())

        // Texte bloqué (télé injoignable, code d'appairage à l'écran) : la touche n'attend que le délai
        val bloque = CompletableDeferred<Unit>()
        val lent = ordre.lancer(portee) { bloque.await() }
        val debut = System.nanoTime()
        ordre.laisserPasserTexte(200)
        assertTrue((System.nanoTime() - debut) / 1_000_000 in 150..1_500)
        bloque.complete(Unit)
        lent.join()
    }
}
