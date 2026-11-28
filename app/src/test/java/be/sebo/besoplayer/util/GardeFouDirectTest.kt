package be.sebo.besoplayer.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sur la télé, la mise à jour des listes en fond attend la fin de la vidéo, et un direct figé 20 s est relancé
 * (27/11/2026 : TF1 à 4 images par seconde pendant la mise à jour des séries de Prime, puis figée 5 minutes).
 */
class GardeFouDirectTest {

    @Test
    fun teleEnLectureReporteLaMiseAJourDeFond() {
        assertFalse(GardeFouDirect.miseAJourPermise(estTele = true, miseAJourDeFond = true, videoEnCours = true))
    }

    @Test
    fun teleSansVideoFaitLaMiseAJour() {
        assertTrue(GardeFouDirect.miseAJourPermise(estTele = true, miseAJourDeFond = true, videoEnCours = false))
    }

    @Test
    fun miseAJourDemandeePasseMemePendantUneVideo() {
        // Premier chargement ou actualisation à la main : la personne l'attend
        assertTrue(GardeFouDirect.miseAJourPermise(estTele = true, miseAJourDeFond = false, videoEnCours = true))
    }

    @Test
    fun telephoneNAttendPas() {
        assertTrue(GardeFouDirect.miseAJourPermise(estTele = false, miseAJourDeFond = true, videoEnCours = true))
    }

    @Test
    fun seuleLaMiseAJourDeFondDeLaTeleSeTientHorsVideo() {
        // 28/11/2026 : attendre 30 s sans vidéo et s'arrêter si une vidéo démarre (util/HorsVideo)
        assertTrue(GardeFouDirect.tenirHorsVideo(estTele = true, miseAJourDeFond = true))
        assertFalse(GardeFouDirect.tenirHorsVideo(estTele = true, miseAJourDeFond = false))
        assertFalse(GardeFouDirect.tenirHorsVideo(estTele = false, miseAJourDeFond = true))
    }

    @Test
    fun directEnAttenteDepuis20sEstRelance() {
        assertTrue(GardeFouDirect.doitRelancer(enAttenteDepuisMs = 1_000L, maintenantMs = 21_000L, relancesFaites = 0, relancesMax = 5))
    }

    @Test
    fun attenteCourteNeRelancePas() {
        // Recharges de quelques secondes (serveur lent) : le lecteur repart seul, pas de relance
        assertFalse(GardeFouDirect.doitRelancer(enAttenteDepuisMs = 1_000L, maintenantMs = 20_999L, relancesFaites = 0, relancesMax = 5))
    }

    @Test
    fun plusDeRelanceAuDelaDuMaximum() {
        assertFalse(GardeFouDirect.doitRelancer(enAttenteDepuisMs = 0L, maintenantMs = 60_000L, relancesFaites = 5, relancesMax = 5))
        assertTrue(GardeFouDirect.doitRelancer(enAttenteDepuisMs = 0L, maintenantMs = 60_000L, relancesFaites = 4, relancesMax = 5))
    }
}
