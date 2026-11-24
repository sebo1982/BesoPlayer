package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.FenetresLecture.Geste
import be.sebo.besoplayer.util.FenetresLecture.Touche
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sur la télé, OK accepte la fenêtre affichée et Retour la masque (24/11/2026) : avant, OK ouvrait les menus et la
 * fenêtre « épisode suivant » ne pouvait pas être choisie.
 */
class FenetresLectureTest {

    private fun geste(touche: Touche, suivant: Boolean = false, intro: Boolean = false, menus: Boolean = false, fiche: Boolean = false) =
        FenetresLecture.geste(touche, suivant, intro, menus, fiche)

    @Test
    fun okSurEpisodeSuivantLanceLeSuivant() {
        assertEquals(Geste.EPISODE_SUIVANT, geste(Touche.OK, suivant = true))
    }

    @Test
    fun retourSurEpisodeSuivantLaMasque() {
        assertEquals(Geste.MASQUER_SUIVANT, geste(Touche.RETOUR, suivant = true))
    }

    @Test
    fun okEtRetourSurPasserLIntro() {
        assertEquals(Geste.PASSER_INTRO, geste(Touche.OK, intro = true))
        assertEquals(Geste.MASQUER_INTRO, geste(Touche.RETOUR, intro = true))
    }

    @Test
    fun lesDeuxFenetresEpisodeSuivantDAbord() {
        assertEquals(Geste.EPISODE_SUIVANT, geste(Touche.OK, suivant = true, intro = true))
        assertEquals(Geste.MASQUER_SUIVANT, geste(Touche.RETOUR, suivant = true, intro = true))
    }

    @Test
    fun sansFenetreLesTouchesGardentLeurRole() {
        assertEquals(Geste.AUCUN, geste(Touche.OK))
        assertEquals(Geste.AUCUN, geste(Touche.RETOUR))
    }

    @Test
    fun menusOuFicheAffichesLesTouchesGardentLeurRole() {
        assertEquals(Geste.AUCUN, geste(Touche.OK, suivant = true, menus = true))
        assertEquals(Geste.AUCUN, geste(Touche.RETOUR, intro = true, menus = true))
        assertEquals(Geste.AUCUN, geste(Touche.OK, suivant = true, fiche = true))
    }

    @Test
    fun autresTouchesNonConcernees() {
        assertEquals(Geste.AUCUN, geste(Touche.AUTRE, suivant = true, intro = true))
    }

    @Test
    fun fenetreMasqueeNeRevientPasPourLaMemeVideo() {
        assertTrue(FenetresLecture.peutAfficher("xtream_series_ep_3_1002", null))
        assertFalse(FenetresLecture.peutAfficher("xtream_series_ep_3_1002", "xtream_series_ep_3_1002"))
        assertTrue(FenetresLecture.peutAfficher("xtream_series_ep_3_1003", "xtream_series_ep_3_1002"))
    }
}
