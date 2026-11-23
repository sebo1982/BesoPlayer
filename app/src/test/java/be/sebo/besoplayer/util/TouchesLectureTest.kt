package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.TouchesLecture.Geste
import be.sebo.besoplayer.util.TouchesLecture.Touche
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 22/11/2026 : les touches pause et avance rapide de la télécommande de la télé agissaient deux fois
 * (voir TouchesLecture).
 */
class TouchesLectureTest {

    private fun geste(t: Touche, video: Boolean = true, navigable: Boolean = true, lecture: Boolean = true) =
        TouchesLecture.geste(t, video, navigable, lecture)

    @Test
    fun lecturePauseBasculeUneSeuleFois() {
        assertEquals(Geste.METTRE_EN_PAUSE, geste(Touche.LECTURE_PAUSE, lecture = true))
        assertEquals(Geste.LIRE, geste(Touche.LECTURE_PAUSE, lecture = false))
    }

    @Test
    fun pauseEtLectureSeparees() {
        assertEquals(Geste.METTRE_EN_PAUSE, geste(Touche.PAUSE, lecture = false))
        assertEquals(Geste.LIRE, geste(Touche.LECTURE, lecture = true))
    }

    @Test
    fun avanceRapideAvanceDansUnFilmOuUnEpisode() {
        assertEquals(Geste.AVANCER, geste(Touche.AVANCE_RAPIDE))
        assertEquals(Geste.RECULER, geste(Touche.RETOUR_RAPIDE))
    }

    @Test
    fun suivantEtPrecedentInchanges() {
        assertEquals(Geste.SUIVANT, geste(Touche.SUIVANT))
        assertEquals(Geste.PRECEDENT_OU_DEBUT, geste(Touche.PRECEDENT))
    }

    @Test
    fun chaineEnDirectGardeLeComportementDAvant() {
        assertEquals(Geste.SUIVANT, geste(Touche.AVANCE_RAPIDE, navigable = false))
        assertEquals(Geste.PRECEDENT_OU_DEBUT, geste(Touche.RETOUR_RAPIDE, navigable = false))
    }

    @Test
    fun sansVideoLesTouchesDeNavigationNeSontPasPrises() {
        for (t in listOf(Touche.AVANCE_RAPIDE, Touche.RETOUR_RAPIDE, Touche.SUIVANT, Touche.PRECEDENT)) {
            assertEquals(Geste.RIEN, geste(t, video = false))
            assertFalse(TouchesLecture.traitee(t, videoChargee = false))
            assertTrue(TouchesLecture.traitee(t, videoChargee = true))
        }
    }

    @Test
    fun ficheOuverteSurUneVideoNeChangePasDEpisode() {
        for (t in listOf(Touche.AVANCE_RAPIDE, Touche.RETOUR_RAPIDE, Touche.SUIVANT, Touche.PRECEDENT)) {
            assertEquals(Geste.GARDER, TouchesLecture.geste(t, videoChargee = true, navigable = true, lectureDemandee = false, ficheOuverte = true))
            assertTrue(TouchesLecture.traitee(t, videoChargee = true, ficheOuverte = true))
        }
        // Lecture sur une fiche : la vidéo en pause dessous reprend (PlayerViewModel ferme alors la fiche)
        assertEquals(Geste.LIRE, TouchesLecture.geste(Touche.LECTURE_PAUSE, videoChargee = true, navigable = true, lectureDemandee = false, ficheOuverte = true))
        // Sans vidéo, la fiche garde son comportement : la touche lui revient, l'écran ne la prend pas
        assertEquals(Geste.RIEN, TouchesLecture.geste(Touche.SUIVANT, videoChargee = false, navigable = false, lectureDemandee = false, ficheOuverte = true))
    }

    @Test
    fun lectureePauseEtStopToujoursPrises() {
        for (t in listOf(Touche.LECTURE, Touche.PAUSE, Touche.LECTURE_PAUSE, Touche.STOP)) {
            assertTrue(TouchesLecture.traitee(t, videoChargee = false))
            assertTrue(TouchesLecture.traitee(t, videoChargee = true))
        }
    }
}
