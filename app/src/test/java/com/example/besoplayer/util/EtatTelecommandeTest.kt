package com.example.besoplayer.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** La télé ne pousse son état au téléphone que s'il a changé et qu'un téléphone l'écoute (mesure du 20/11/2026). */
class EtatTelecommandeTest {

    private val pret = 3 // Player.STATE_READY
    private val memoire = 2 // Player.STATE_BUFFERING

    // --- Décision d'envoi ---

    @Test
    fun premierEtatToujoursEnvoye() {
        assertTrue(DecisionEnvoiEtat().aChange(pret, true, "ch1", 0, 0))
    }

    @Test
    fun lectureQuiAvanceNormalementNEnvoiePlusRien() {
        val d = DecisionEnvoiEtat()
        d.noter(pret, true, "ch1", 10_000, 1_000)
        // Avant : un envoi toutes les 2 s. Maintenant : rien tant que la lecture suit son cours.
        for (s in 1..60) {
            assertFalse(d.aChange(pret, true, "ch1", 10_000L + s * 1_000, 1_000L + s * 1_000))
        }
    }

    @Test
    fun pauseEtRepriseEnvoyees() {
        val d = DecisionEnvoiEtat()
        d.noter(pret, true, "ch1", 10_000, 1_000)
        assertTrue(d.aChange(pret, false, "ch1", 12_000, 3_000))
        d.noter(pret, false, "ch1", 12_000, 3_000)
        // En pause, la position ne bouge pas : rien à envoyer
        assertFalse(d.aChange(pret, false, "ch1", 12_000, 30_000))
        assertTrue(d.aChange(pret, true, "ch1", 12_000, 31_000))
    }

    @Test
    fun miseEnMemoireEtAutreChaineEnvoyees() {
        val d = DecisionEnvoiEtat()
        d.noter(pret, true, "ch1", 10_000, 1_000)
        assertTrue(d.aChange(memoire, true, "ch1", 11_000, 2_000))
        assertTrue(d.aChange(pret, true, "ch2", 0, 2_000))
    }

    @Test
    fun sautDePositionEnvoye() {
        val d = DecisionEnvoiEtat()
        d.noter(pret, true, "film", 60_000, 1_000)
        // Avance rapide de 30 s avec la télécommande de la télé
        assertTrue(d.aChange(pret, true, "film", 92_000, 3_000))
        // Petit écart de lecture (moins de 5 s) : rien
        assertFalse(d.aChange(pret, true, "film", 63_500, 3_000))
    }

    // --- Écoute du téléphone ---

    @Test
    fun aucunTelephoneTantQuIlNAPasEcrit() {
        assertFalse(EcouteTelephone().aLEcoute(5_000))
    }

    @Test
    fun telephoneEcouteJusquALaFinDeLaFenetre() {
        val e = EcouteTelephone(fenetreMs = 20_000)
        e.noterMessage(100_000)
        assertTrue(e.aLEcoute(119_999))
        assertFalse(e.aLEcoute(120_000))
        // Sa question suivante prolonge l'écoute
        e.noterMessage(118_000)
        assertTrue(e.aLEcoute(130_000))
    }

    @Test
    fun telephoneVerrouilleResteEcouteMemeSiUneQuestionSePerd() {
        val e = EcouteTelephone()
        e.noterMessage(0)
        // Question suivante attendue à 60 s, perdue : la télé prévient encore jusqu'à celle de 120 s
        assertTrue(e.aLEcoute(RythmeBesoLink.QUESTION_ARRIERE_PLAN_MS))
        assertTrue(e.aLEcoute(2 * RythmeBesoLink.QUESTION_ARRIERE_PLAN_MS + 5_000))
        // Téléphone parti ou BesoPlayer fermé : la télé se tait d'elle-même
        assertFalse(e.aLEcoute(RythmeBesoLink.ECOUTE_TELE_MS))
    }

    // --- Rythme et ports (21/11/2026) ---

    @Test
    fun questionsDuTelephoneEspacees() {
        assertTrue(RythmeBesoLink.QUESTION_TELECOMMANDE_MS >= 15_000)
        assertTrue(RythmeBesoLink.QUESTION_ARRIERE_PLAN_MS >= 60_000)
        assertTrue(RythmeBesoLink.QUESTION_TELECOMMANDE_MS <= RythmeBesoLink.QUESTION_ARRIERE_PLAN_MS)
    }

    @Test
    fun ecouteDeLaTeleCouvreDeuxQuestionsDArrierePlan() {
        assertTrue(RythmeBesoLink.ECOUTE_TELE_MS > 2 * RythmeBesoLink.QUESTION_ARRIERE_PLAN_MS)
    }

    @Test
    fun portsDEcouteFixesEt8080EnPremier() {
        val ports = RythmeBesoLink.PORTS_ECOUTE
        assertTrue(ports.first() == 8080)
        assertTrue(ports.size >= 2)
        assertTrue(ports.distinct().size == ports.size)
        assertTrue(ports.all { it in 1024..65535 })
    }

    @Test
    fun deuxEchecsCoupentLesEnvoisJusquAuMessageSuivant() {
        val e = EcouteTelephone()
        e.noterMessage(0)
        e.noterEchec()
        assertTrue(e.aLEcoute(1_000))
        e.noterEchec()
        assertFalse(e.aLEcoute(1_000))
        e.noterMessage(2_000)
        assertTrue(e.aLEcoute(2_500))
    }

    @Test
    fun unSuccesEffaceLesEchecs() {
        val e = EcouteTelephone()
        e.noterMessage(0)
        e.noterEchec()
        e.noterSucces()
        e.noterEchec()
        assertTrue(e.aLEcoute(1_000))
    }
}
