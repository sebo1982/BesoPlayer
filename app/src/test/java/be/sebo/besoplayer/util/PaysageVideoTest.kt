package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.PaysageVideo.Orientation
import be.sebo.besoplayer.viewmodel.Screen
import org.junit.Assert.assertEquals
import org.junit.Test

/** Paysage pendant les vidéos du téléphone (11/12/2026) : dès le début de la vidéo, réglage allumé par défaut. */
class PaysageVideoTest {

    private fun decider(
        reglage: Boolean? = true,
        estTele: Boolean = false,
        video: Boolean = true,
        ecran: Screen = Screen.CHANNELS,
        imageDansImage: Boolean = false
    ) = PaysageVideo.decider(reglage, estTele, video, ecran, imageDansImage)

    @Test
    fun paysageDesQuUneVideoJoueSurLeTelephone() {
        assertEquals(Orientation.PAYSAGE, decider())
    }

    @Test
    fun paysageAussiSousLesListesLAccueilLeGuideEtLesReglages() {
        // Sébastien, 11/12/2026 14:34 : « dès le début de la vidéo, avec les listes discrètes en paysage par-dessus »
        for (ecran in Screen.entries.filter { it != Screen.REMOTE_CONTROL }) {
            assertEquals(ecran.name, Orientation.PAYSAGE, decider(ecran = ecran))
        }
    }

    @Test
    fun laTelecommandeResteLibre() {
        assertEquals(Orientation.LIBRE, decider(ecran = Screen.REMOTE_CONTROL))
    }

    @Test
    fun sansVideoLeTelephoneRedevientLibre() {
        // Vidéo arrêtée, radio, envoi à la télé ou à un Chromecast : ListeSurVideo.videoSurLeTelephone vaut faux
        assertEquals(Orientation.LIBRE, decider(video = false))
        for (radio in listOf(false, true)) for (chromecast in listOf(false, true)) {
            val video = ListeSurVideo.videoSurLeTelephone(chaineLancee = true, radio = radio, chromecast = chromecast)
            val attendu = if (!radio && !chromecast) Orientation.PAYSAGE else Orientation.LIBRE
            assertEquals("radio=$radio chromecast=$chromecast", attendu, decider(video = video))
        }
        assertEquals(Orientation.LIBRE, decider(video = ListeSurVideo.videoSurLeTelephone(false, false, false)))
    }

    @Test
    fun reglageCoupeRendLOrientationLibre() {
        assertEquals(Orientation.LIBRE, decider(reglage = false))
        assertEquals(Orientation.LIBRE, decider(reglage = false, ecran = Screen.HOME))
    }

    @Test
    fun reglagePasEncoreLuNeToucheARien() {
        assertEquals(Orientation.INCHANGEE, decider(reglage = null))
        assertEquals(Orientation.INCHANGEE, decider(reglage = null, video = false))
    }

    @Test
    fun imageDansImageNeToucheARien() {
        assertEquals(Orientation.INCHANGEE, decider(imageDansImage = true))
        assertEquals(Orientation.INCHANGEE, decider(imageDansImage = true, video = false))
        assertEquals(Orientation.INCHANGEE, decider(imageDansImage = true, reglage = false))
    }

    @Test
    fun jamaisSurLaTele() {
        assertEquals(Orientation.LIBRE, decider(estTele = true))
        assertEquals(Orientation.LIBRE, decider(estTele = true, imageDansImage = true))
        assertEquals(Orientation.LIBRE, decider(estTele = true, reglage = null))
    }
}
