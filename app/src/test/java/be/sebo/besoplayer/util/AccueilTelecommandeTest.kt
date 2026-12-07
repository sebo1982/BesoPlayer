package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.AccueilTelecommande.Geste
import org.junit.Assert.assertEquals
import org.junit.Test

/** Bouton maison de la télécommande du téléphone, reçu par la télé (07/12/2026). */
class AccueilTelecommandeTest {

    @Test
    fun rienNeJoueAccueilSeul() {
        assertEquals(Geste.ACCUEIL, AccueilTelecommande.decider(estTele = true, videoChargee = false, radio = false, direct = false))
    }

    @Test
    fun directContinueDerriereLAccueil() {
        assertEquals(Geste.DIRECT_DERRIERE, AccueilTelecommande.decider(estTele = true, videoChargee = true, radio = false, direct = true))
    }

    @Test
    fun filmOuEpisodeEnPauseDerriere() {
        assertEquals(Geste.VIDEO_EN_PAUSE, AccueilTelecommande.decider(estTele = true, videoChargee = true, radio = false, direct = false))
    }

    @Test
    fun radioContinue() {
        assertEquals(Geste.RADIO, AccueilTelecommande.decider(estTele = true, videoChargee = true, radio = true, direct = false))
        // Même si elle passait pour une chaîne : la radio d'abord
        assertEquals(Geste.RADIO, AccueilTelecommande.decider(estTele = true, videoChargee = true, radio = true, direct = true))
    }

    @Test
    fun pasUneTeleAccueilSansToucherALaLecture() {
        assertEquals(Geste.ACCUEIL, AccueilTelecommande.decider(estTele = false, videoChargee = true, radio = false, direct = false))
        assertEquals(Geste.ACCUEIL, AccueilTelecommande.decider(estTele = false, videoChargee = true, radio = false, direct = true))
    }
}
