package com.example.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mémoire des adresses trouvées par la recherche chiffrée (mesure du 21/11/2026). */
class MemoireAdressesTest {

    private var maintenant = 0L
    private var appels = 0

    private fun memoire() = MemoireAdresses<String>(horloge = { maintenant })

    private fun source(reponse: List<String>): (String) -> List<String> = { appels++; reponse }

    private val enPanne: (String) -> List<String> = { appels++; throw java.net.UnknownHostException("panne") }

    @Test
    fun adresseReutiliseePendantCinqMinutes() {
        val m = memoire()
        assertEquals(listOf("10.0.0.1"), m.chercher("serveur", source(listOf("10.0.0.1"))))
        maintenant = 4 * 60_000L
        assertEquals(listOf("10.0.0.1"), m.chercher("serveur", source(listOf("10.0.0.9"))))
        // Une seule question au service de recherche pour un démarrage et ses sauts
        assertEquals(1, appels)
    }

    @Test
    fun adresseRedemandeeApresCinqMinutes() {
        val m = memoire()
        m.chercher("serveur", source(listOf("10.0.0.1")))
        maintenant = 5 * 60_000L
        assertEquals(listOf("10.0.0.2"), m.chercher("serveur", source(listOf("10.0.0.2"))))
        assertEquals(2, appels)
    }

    @Test
    fun ancienneAdresseEnSecoursSiLaRechercheEchoue() {
        val m = memoire()
        m.chercher("serveur", source(listOf("10.0.0.1")))
        maintenant = 30 * 60_000L
        assertEquals(listOf("10.0.0.1"), m.chercher("serveur", enPanne))
    }

    @Test(expected = java.net.UnknownHostException::class)
    fun echecTransmisSansAdresseConnue() {
        memoire().chercher("serveur", enPanne)
    }

    @Test(expected = java.net.UnknownHostException::class)
    fun pasDeSecoursAuDelaDUneHeure() {
        val m = memoire()
        m.chercher("serveur", source(listOf("10.0.0.1")))
        maintenant = 61 * 60_000L
        m.chercher("serveur", enPanne)
    }

    @Test
    fun reponseVideNonGardee() {
        val m = memoire()
        assertTrue(m.chercher("serveur", source(emptyList())).isEmpty())
        assertEquals(listOf("10.0.0.1"), m.chercher("serveur", source(listOf("10.0.0.1"))))
        assertEquals(2, appels)
    }

    @Test
    fun viderOublieTout() {
        val m = memoire()
        m.chercher("serveur", source(listOf("10.0.0.1")))
        m.vider()
        assertEquals(listOf("10.0.0.2"), m.chercher("serveur", source(listOf("10.0.0.2"))))
    }

    @Test
    fun nomsDifferentsGardesAPart() {
        val m = memoire()
        m.chercher("portail", source(listOf("10.0.0.1")))
        assertEquals(listOf("10.0.0.5"), m.chercher("fichiers", source(listOf("10.0.0.5"))))
        assertEquals(listOf("10.0.0.1"), m.chercher("portail", source(listOf("10.0.0.9"))))
    }

    @Test
    fun capaciteBornee() {
        val m = MemoireAdresses<String>(capacite = 3, horloge = { maintenant })
        for (i in 1..10) m.chercher("serveur$i", source(listOf("10.0.0.$i")))
        // Le dernier reste en mémoire, la mémoire ne grossit pas sans fin
        assertEquals(listOf("10.0.0.10"), m.chercher("serveur10", source(listOf("autre"))))
    }
}
