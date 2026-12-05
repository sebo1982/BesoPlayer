package be.sebo.besoplayer.util

import be.sebo.besoplayer.viewmodel.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Listes du téléphone par-dessus une vidéo (05/12/2026) : discrètes, et effacées après 10 s sans geste. */
class ListeSurVideoTest {

    @Test
    fun discreteSurLesCinqListesDuTelephonePendantUneVideo() {
        for (ecran in listOf(Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.FAVORITES)) {
            assertTrue(ecran.name, ListeSurVideo.discrete(estTele = false, ecran = ecran, video = true))
        }
    }

    @Test
    fun jamaisSurLaTeleNiSansVideo() {
        assertFalse(ListeSurVideo.discrete(estTele = true, ecran = Screen.CHANNELS, video = true))
        assertFalse(ListeSurVideo.discrete(estTele = false, ecran = Screen.CHANNELS, video = false))
    }

    @Test
    fun accueilEtGuideAussi() {
        // Sébastien, 05/12/2026 16:06 : « L'Accueil et le Guide… le même traitement »
        assertTrue(ListeSurVideo.discrete(estTele = false, ecran = Screen.HOME, video = true))
        assertTrue(ListeSurVideo.discrete(estTele = false, ecran = Screen.EPG_GUIDE, video = true))
        assertFalse(ListeSurVideo.discrete(estTele = true, ecran = Screen.EPG_GUIDE, video = true))
        assertFalse(ListeSurVideo.discrete(estTele = false, ecran = Screen.HOME, video = false))
        // Ce ne sont pas des listes : la colonne de ChannelListScreen ne les concerne pas
        assertFalse(ListeSurVideo.ecranDeListe(Screen.HOME))
        assertFalse(ListeSurVideo.ecranDeListe(Screen.EPG_GUIDE))
    }

    @Test
    fun reglagesComptesEtTelecommandeNeChangentPas() {
        for (ecran in listOf(Screen.SETTINGS, Screen.ACCOUNTS, Screen.REMOTE_CONTROL)) {
            assertFalse(ecran.name, ListeSurVideo.discrete(estTele = false, ecran = ecran, video = true))
        }
    }

    @Test
    fun niRadioNiChromecastNiRienDeLance() {
        assertTrue(ListeSurVideo.videoSurLeTelephone(chaineLancee = true, radio = false, chromecast = false))
        assertFalse(ListeSurVideo.videoSurLeTelephone(chaineLancee = true, radio = true, chromecast = false))
        assertFalse(ListeSurVideo.videoSurLeTelephone(chaineLancee = true, radio = false, chromecast = true))
        assertFalse(ListeSurVideo.videoSurLeTelephone(chaineLancee = false, radio = false, chromecast = false))
    }

    @Test
    fun voileDerriereLesMenus() {
        assertEquals(0.05f, ListeSurVideo.voile(listeVisible = false, discrete = false, ecran = Screen.CHANNELS), 0f)
        assertEquals(0.05f, ListeSurVideo.voile(listeVisible = false, discrete = true, ecran = Screen.CHANNELS), 0f)
        assertEquals(0f, ListeSurVideo.voile(listeVisible = true, discrete = true, ecran = Screen.CHANNELS), 0f)
        assertEquals(0f, ListeSurVideo.voile(listeVisible = true, discrete = true, ecran = Screen.EPG_GUIDE), 0f)
        assertEquals(0.3f, ListeSurVideo.voile(listeVisible = true, discrete = false, ecran = Screen.CHANNELS), 0f)
    }

    @Test
    fun accueilGardeSonVoileFauteDeFond() {
        // Ses textes sont posés directement sur la vidéo : sans voile, ils seraient illisibles sur une image claire
        assertEquals(0.3f, ListeSurVideo.voile(listeVisible = true, discrete = true, ecran = Screen.HOME), 0f)
    }

    @Test
    fun fondPlusClairQuAvantEtLisible() {
        // Plus clair que l'ancien fond, mais assez sombre sous les noms (à gauche) pour rester lisible
        assertTrue(ListeSurVideo.ALPHA_GAUCHE < ListeSurVideo.ALPHA_NORMAL)
        assertTrue(ListeSurVideo.ALPHA_DROITE < ListeSurVideo.ALPHA_GAUCHE)
        assertTrue(ListeSurVideo.ALPHA_DROITE >= 0.5f)
        // Le Guide, plein de petits textes, reste un peu plus sombre que la liste, mais jamais plein
        assertTrue(ListeSurVideo.GUIDE_GAUCHE < 1f && ListeSurVideo.GUIDE_DROITE < ListeSurVideo.GUIDE_GAUCHE)
        assertTrue(ListeSurVideo.GUIDE_DROITE >= ListeSurVideo.ALPHA_DROITE)
        // Cartes de l'Accueil : assez sombres pour leurs lignes grises, sans cacher la vidéo autour
        assertTrue(ListeSurVideo.CARTE_ACCUEIL in 0.5f..0.7f)
    }

    @Test
    fun effaceeApresDixSecondesSansGeste() {
        assertFalse(cacher(depuis = 9_999L))
        assertTrue(cacher(depuis = 10_000L))
        assertTrue(cacher(depuis = 25_000L))
    }

    @Test
    fun jamaisEnPauseNiPendantUneSaisieNiSousUneFenetre() {
        assertFalse(cacher(depuis = 30_000L, videoQuiAvance = false))
        assertFalse(cacher(depuis = 30_000L, saisie = true))
        assertFalse(cacher(depuis = 30_000L, fenetreOuverte = true))
        assertFalse(cacher(depuis = 30_000L, discrete = false))
    }

    // ── Télé : le menu de gauche et ses écrans (Sébastien, 05/12/2026 18:21 : « 2 ») ──────────────────────────────

    @Test
    fun teleDiscreteSurListesAccueilEtGuideAvecUneVideo() {
        for (ecran in listOf(Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.FAVORITES, Screen.HOME, Screen.EPG_GUIDE)) {
            assertTrue(ecran.name, ListeSurVideo.discreteTele(ecran, video = true))
            assertFalse(ecran.name, ListeSurVideo.discreteTele(ecran, video = false))
        }
        for (ecran in listOf(Screen.SETTINGS, Screen.ACCOUNTS, Screen.REMOTE_CONTROL)) {
            assertFalse(ecran.name, ListeSurVideo.discreteTele(ecran, video = true))
        }
    }

    @Test
    fun teleVideoDerriereSaufRadioEtSansRienDeLance() {
        assertTrue(ListeSurVideo.videoDerriereTele(chaineLancee = true, radio = false))
        assertFalse(ListeSurVideo.videoDerriereTele(chaineLancee = true, radio = true))
        assertFalse(ListeSurVideo.videoDerriereTele(chaineLancee = false, radio = false))
    }

    @Test
    fun teleEffaceeSeulementSurUneChaineEnDirect() {
        // Chaîne en direct (écran scindé) sur une liste, l'Accueil ou le Guide : oui
        assertTrue(ListeSurVideo.effacableTele(ecranScinde = true, ecran = Screen.CHANNELS, video = true))
        assertTrue(ListeSurVideo.effacableTele(ecranScinde = true, ecran = Screen.HOME, video = true))
        assertTrue(ListeSurVideo.effacableTele(ecranScinde = true, ecran = Screen.EPG_GUIDE, video = true))
        // Film ou épisode en pause (menus en plein écran, pas scindé) : les menus restent
        assertFalse(ListeSurVideo.effacableTele(ecranScinde = false, ecran = Screen.MOVIES, video = true))
        // Réglages et Comptes, même sur un direct : on y règle des choses, ils restent
        assertFalse(ListeSurVideo.effacableTele(ecranScinde = true, ecran = Screen.SETTINGS, video = true))
        assertFalse(ListeSurVideo.effacableTele(ecranScinde = true, ecran = Screen.ACCOUNTS, video = true))
        // Sans vidéo
        assertFalse(ListeSurVideo.effacableTele(ecranScinde = true, ecran = Screen.CHANNELS, video = false))
    }

    @Test
    fun teleApresDixSecondesSansToucheEtJamaisSousUneFenetre() {
        // Même règle que le téléphone, avec ce que la télé décide
        val discrete = ListeSurVideo.effacableTele(ecranScinde = true, ecran = Screen.CHANNELS, video = true)
        assertFalse(cacher(depuis = 9_999L, discrete = discrete))
        assertTrue(cacher(depuis = 10_000L, discrete = discrete))
        assertFalse(cacher(depuis = 30_000L, discrete = discrete, fenetreOuverte = true))
        assertFalse(cacher(depuis = 30_000L, discrete = discrete, videoQuiAvance = false))
        assertFalse(cacher(depuis = 30_000L, discrete = discrete, saisie = true))
    }

    @Test
    fun teleQuiPoseLeFond() {
        for (ecran in listOf(Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.FAVORITES, Screen.HOME)) {
            assertEquals(ecran.name, ListeSurVideo.FondTele.DEGRADE, ListeSurVideo.fondTele(ecran))
        }
        assertEquals(ListeSurVideo.FondTele.GUIDE, ListeSurVideo.fondTele(Screen.EPG_GUIDE))
        for (ecran in listOf(Screen.SETTINGS, Screen.ACCOUNTS, Screen.REMOTE_CONTROL)) {
            assertEquals(ecran.name, ListeSurVideo.FondTele.FORMULAIRE, ListeSurVideo.fondTele(ecran))
        }
    }

    @Test
    fun teleDegradeEnDirectFinitTransparentSansCoupure() {
        val points = ListeSurVideo.degradeTele(ecranScinde = true)
        // De gauche à droite, toujours plus clair
        assertEquals(points.map { it.first }.sorted(), points.map { it.first })
        assertEquals(points.map { it.second }.sortedDescending(), points.map { it.second })
        // Il commence là où finit le menu de gauche (pas de marche entre les deux) et finit transparent sur la vidéo
        assertEquals(ListeSurVideo.TELE_MENU_LISTE, points.first().second, 0f)
        assertEquals(1f to 0f, points.last())
        // Sous les noms, assez sombre pour lire ; plus clair qu'avant (noir plein en écran scindé, liste à 95 %)
        assertTrue(points.first().second in 0.7f..0.85f)
        assertTrue(ListeSurVideo.TELE_DIRECT_DROITE >= 0.5f)
    }

    @Test
    fun teleDegradeEnPauseResteLisibleSousLApercu() {
        val points = ListeSurVideo.degradeTele(ecranScinde = false)
        assertEquals(points.map { it.first }.sorted(), points.map { it.first })
        assertEquals(points.map { it.second }.sortedDescending(), points.map { it.second })
        assertEquals(ListeSurVideo.TELE_MENU_LISTE, points.first().second, 0f)
        // Jamais transparent : le résumé du film et ses lignes grises sont posés dessus
        assertTrue(points.last().second >= 0.6f)
        // Plus clair que l'ancien voile de 80 % sous une liste à 95 %
        assertTrue(points.all { it.second < 0.8f })
    }

    @Test
    fun teleMenuDeGaucheUnPeuPlusSombreQueLaListe() {
        assertTrue(ListeSurVideo.TELE_MENU_BORD > ListeSurVideo.TELE_MENU_LISTE)
        assertTrue(ListeSurVideo.TELE_MENU_BORD < 1f)
        // Réglages et Comptes : presque pleins, mais la vidéo reste devinable
        assertTrue(ListeSurVideo.TELE_FORMULAIRE in 0.85f..0.95f)
    }

    private fun cacher(
        depuis: Long,
        discrete: Boolean = true,
        videoQuiAvance: Boolean = true,
        saisie: Boolean = false,
        fenetreOuverte: Boolean = false
    ) = ListeSurVideo.aCacher(discrete, videoQuiAvance, saisie, fenetreOuverte, depuis)
}
