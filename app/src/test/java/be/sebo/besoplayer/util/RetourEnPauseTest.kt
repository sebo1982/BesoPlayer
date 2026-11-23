package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.RetourEnPause.Geste
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 22/11/2026 : sur la télé, une vidéo en pause permet de revenir aux menus sans l'arrêter (voir RetourEnPause).
 */
class RetourEnPauseTest {

    private fun decider(
        estTele: Boolean = true,
        videoALaDemande: Boolean = true,
        enPause: Boolean = true,
        ecranScinde: Boolean = false,
        barreOuMenus: Boolean = false,
        menus: Boolean = false,
        menusSurLaVideo: Boolean = false,
        dansUnDossier: Boolean = false
    ) = RetourEnPause.decider(estTele, videoALaDemande, enPause, ecranScinde, barreOuMenus, menus, menusSurLaVideo, dansUnDossier)

    @Test
    fun pleinEcranEnPauseAfficheDAbordLaBarre() {
        assertEquals(Geste.BARRE, decider())
    }

    @Test
    fun barreAfficheeEnPauseOuvreLesMenus() {
        assertEquals(Geste.MENUS, decider(barreOuMenus = true))
    }

    @Test
    fun menusSurLaVideoRemontentDUnDossier() {
        assertEquals(Geste.DOSSIER_PARENT, decider(barreOuMenus = true, menus = true, menusSurLaVideo = true, dansUnDossier = true))
    }

    @Test
    fun menusSurLaVideoALaRacineRamenentALaVideo() {
        assertEquals(Geste.VIDEO, decider(barreOuMenus = true, menus = true, menusSurLaVideo = true))
    }

    @Test
    fun menusSurLaVideoQuiAReprisRamenentAussiALaVideo() {
        assertEquals(Geste.VIDEO, decider(enPause = false, barreOuMenus = true, menus = true, menusSurLaVideo = true))
    }

    @Test
    fun videoQuiTourneGardeLeRetourHabituel() {
        // Barre, puis arrêt : comme avant
        assertEquals(Geste.HABITUEL, decider(enPause = false))
        assertEquals(Geste.HABITUEL, decider(enPause = false, barreOuMenus = true))
    }

    @Test
    fun telephoneInchange() {
        assertEquals(Geste.HABITUEL, decider(estTele = false))
        assertEquals(Geste.HABITUEL, decider(estTele = false, barreOuMenus = true))
    }

    @Test
    fun chaineEnDirectOuEcranScindeInchanges() {
        assertEquals(Geste.HABITUEL, decider(videoALaDemande = false, barreOuMenus = true))
        assertEquals(Geste.HABITUEL, decider(ecranScinde = true, barreOuMenus = true, menus = true))
        assertEquals(Geste.HABITUEL, decider(ecranScinde = true, barreOuMenus = true, menus = true, menusSurLaVideo = true))
    }

    @Test
    fun menusOuvertsAutrementGardentLeRetourHabituel() {
        // Menus complets sur une vidéo en pause sans passer par ce chemin : le retour habituel les réduit à la barre
        assertEquals(Geste.HABITUEL, decider(barreOuMenus = true, menus = true))
    }
}
