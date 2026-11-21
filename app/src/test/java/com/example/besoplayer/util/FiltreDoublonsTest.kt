package com.example.besoplayer.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 20/11/2026 : une chaîne envoyée du téléphone démarrait deux fois sur la TV
 * (PlaybackService et PlayerViewModel recevaient tous deux l'ordre « lire »).
 */
class FiltreDoublonsTest {

    @Test
    fun premierOrdreJamaisEcarte() {
        val filtre = FiltreDoublons(5_000)
        assertFalse(filtre.estDoublon("chaine_1" to 0L, 1_000))
    }

    @Test
    fun memeOrdreParLeSecondCheminEstEcarte() {
        val filtre = FiltreDoublons(5_000)
        assertFalse(filtre.estDoublon("chaine_1" to 3_835L, 1_000))
        assertTrue(filtre.estDoublon("chaine_1" to 3_835L, 1_080))
    }

    @Test
    fun autreChaineAcceptee() {
        val filtre = FiltreDoublons(5_000)
        assertFalse(filtre.estDoublon("chaine_1" to 0L, 1_000))
        assertFalse(filtre.estDoublon("chaine_2" to 0L, 1_200))
    }

    @Test
    fun memeChaineAutrePositionAcceptee() {
        val filtre = FiltreDoublons(5_000)
        assertFalse(filtre.estDoublon("film_1" to 0L, 1_000))
        assertFalse(filtre.estDoublon("film_1" to 600_000L, 1_500))
    }

    @Test
    fun memeOrdreRenvoyeApresLeDelaiAccepte() {
        val filtre = FiltreDoublons(5_000)
        assertFalse(filtre.estDoublon("chaine_1" to 0L, 1_000))
        assertFalse(filtre.estDoublon("chaine_1" to 0L, 6_000))
    }

    @Test
    fun unDoublonNeRepousseLePasLeDelai() {
        val filtre = FiltreDoublons(5_000)
        assertFalse(filtre.estDoublon("chaine_1" to 0L, 1_000))
        assertTrue(filtre.estDoublon("chaine_1" to 0L, 4_000))
        // 5,5 s après le premier ordre accepté : nouvel envoi volontaire, accepté
        assertFalse(filtre.estDoublon("chaine_1" to 0L, 6_500))
    }

    @Test
    fun horlogeQuiReculeNeBloquePas() {
        val filtre = FiltreDoublons(5_000)
        assertFalse(filtre.estDoublon("chaine_1" to 0L, 10_000))
        assertFalse(filtre.estDoublon("chaine_1" to 0L, 2_000))
    }
}
