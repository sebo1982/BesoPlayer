package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.OuvertureTelecommande.Question
import org.junit.Assert.assertEquals
import org.junit.Test

/** Télécommande (24/11/2026) : l'appairage se propose une fois par ouverture et par télé, sans questions en double. */
class OuvertureTelecommandeTest {

    private val tele = "10.0.0.20"
    private val autreTele = "10.0.0.21"

    @Test
    fun laPremiereQuestionEstCelleDeLOuverture() {
        val o = OuvertureTelecommande()
        assertEquals(Question.OUVERTURE, o.prochaine(tele))
    }

    @Test
    fun rienNePartPendantLAppairage() {
        val o = OuvertureTelecommande()
        o.prochaine(tele)
        // Saisie du code en cours : les questions des 15 s suivantes attendent, même vers une autre télé
        assertEquals(Question.AUCUNE, o.prochaine(tele))
        assertEquals(Question.AUCUNE, o.prochaine(autreTele))
    }

    @Test
    fun teleJointeAppaireeOuNonOnNInsistePlus() {
        val o = OuvertureTelecommande()
        o.prochaine(tele)
        o.terminer(tele, jointe = true)
        assertEquals(Question.ORDINAIRE, o.prochaine(tele))
        assertEquals(Question.ORDINAIRE, o.prochaine(tele))
    }

    @Test
    fun teleInjoignableLaQuestionSuivanteReessaie() {
        val o = OuvertureTelecommande()
        o.prochaine(tele)
        o.terminer(tele, jointe = false)
        assertEquals(Question.OUVERTURE, o.prochaine(tele))
    }

    @Test
    fun uneAutreTeleChoisieAPropreProposition() {
        val o = OuvertureTelecommande()
        o.prochaine(tele)
        o.terminer(tele, jointe = true)
        assertEquals(Question.OUVERTURE, o.prochaine(autreTele))
    }

    @Test
    fun actualiserProposeDeNouveauLAppairage() {
        val o = OuvertureTelecommande()
        o.prochaine(tele)
        o.terminer(tele, jointe = true)
        o.reprendre()
        assertEquals(Question.OUVERTURE, o.prochaine(tele))
    }

    @Test
    fun uneFinVenueDUneAutreTeleNeLibereRien() {
        val o = OuvertureTelecommande()
        o.prochaine(tele)
        o.terminer(autreTele, jointe = true)
        assertEquals(Question.AUCUNE, o.prochaine(tele))
    }
}
