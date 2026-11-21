package com.example.besoplayer.util

import com.example.besoplayer.viewmodel.Screen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 21/11/2026 : le curseur de la télé se perdait entre le menu de gauche et le contenu (voir PassageCurseur).
 */
class PassageCurseurTest {

    @Test
    fun dejaPoseOnNeRedemandePas() = runBlocking {
        var demandes = 0
        assertTrue(PassageCurseur.insister({ true }, { demandes++ }, pasMs = 1))
        assertEquals(0, demandes)
    }

    @Test
    fun insisteJusquaCeQueLeCurseurSoitPose() = runBlocking {
        var demandes = 0
        val ok = PassageCurseur.insister({ demandes >= 3 }, { demandes++ }, pasMs = 1)
        assertTrue(ok)
        assertEquals(3, demandes)
    }

    @Test
    fun abandonneApresLeNombreDEssais() = runBlocking {
        var demandes = 0
        assertFalse(PassageCurseur.insister({ false }, { demandes++ }, essais = 5, pasMs = 1))
        assertEquals(5, demandes)
    }

    @Test
    fun uneDemandeQuiEchoueNArretePasLesSuivantes() = runBlocking {
        var demandes = 0
        val ok = PassageCurseur.insister({ demandes >= 2 }, { demandes++; if (demandes == 1) throw IllegalStateException("pas encore affiché") }, pasMs = 1)
        assertTrue(ok)
        assertEquals(2, demandes)
    }

    @Test
    fun entreeDuMenuPourChaqueEcran() {
        PassageCurseur.ENTREES.forEach { assertEquals(it, PassageCurseur.entreeDuMenu(it)) }
        assertEquals(Screen.CHANNELS, PassageCurseur.entreeDuMenu(Screen.EPG_GUIDE))
        assertEquals(Screen.HOME, PassageCurseur.entreeDuMenu(Screen.FAVORITES))
        assertEquals(Screen.HOME, PassageCurseur.entreeDuMenu(Screen.REMOTE_CONTROL))
    }

    @Test
    fun retourSurLEntreeOuverteSansPassageParLeMenu() {
        assertEquals(Screen.SERIES, PassageCurseur.entreeDeRetour(Screen.SERIES, null, null))
        assertEquals(Screen.CHANNELS, PassageCurseur.entreeDeRetour(Screen.EPG_GUIDE, null, null))
        assertEquals(Screen.HOME, PassageCurseur.entreeDeRetour(Screen.FAVORITES, null, null))
    }

    @Test
    fun retourSurLaDerniereEntreeTantQueLEcranNAPasChange() {
        // Séries ouvert, curseur monté sur « Films » sans l'ouvrir, puis passé à droite dans le contenu
        assertEquals(Screen.MOVIES, PassageCurseur.entreeDeRetour(Screen.SERIES, Screen.MOVIES, Screen.SERIES))
        assertEquals(Screen.SERIES, PassageCurseur.entreeDeRetour(Screen.SERIES, Screen.SERIES, Screen.SERIES))
    }

    @Test
    fun retourSurLEntreeOuverteQuandLEcranAChange() {
        // OK sur « Films » depuis Séries : l'écran ouvert devient Films
        assertEquals(Screen.MOVIES, PassageCurseur.entreeDeRetour(Screen.MOVIES, Screen.MOVIES, Screen.SERIES))
        // Écran changé sans le menu (retour, raccourci du contenu) : la dernière entrée ne vaut plus
        assertEquals(Screen.HOME, PassageCurseur.entreeDeRetour(Screen.HOME, Screen.SERIES, Screen.SERIES))
    }

    @Test
    fun suiviDesEntreesDuMenu() {
        val e = EntreeFocalisee()
        assertEquals(Screen.SERIES, e.retour(Screen.SERIES))
        // Retour au menu sur Séries, puis montée vers Films : Séries perd le curseur avant que Films le prenne
        e.prise(Screen.SERIES, Screen.SERIES)
        e.quittee(Screen.SERIES)
        e.prise(Screen.MOVIES, Screen.SERIES)
        assertEquals(Screen.MOVIES, e.ecran)
        // Une entrée qui n'a plus le curseur ne doit pas effacer celle qui l'a
        e.quittee(Screen.SERIES)
        assertEquals(Screen.MOVIES, e.ecran)
        // Flèche droite vers le contenu : plus aucune entrée, mais Films reste la dernière
        e.quittee(Screen.MOVIES)
        assertEquals(null, e.ecran)
        assertEquals(Screen.MOVIES, e.retour(Screen.SERIES))
        // L'écran ouvert change ailleurs : retour sur son entrée
        assertEquals(Screen.SETTINGS, e.retour(Screen.SETTINGS))
    }

    @Test
    fun septEntreesDansLOrdreDeLEcran() {
        assertEquals(
            listOf(Screen.HOME, Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.ACCOUNTS, Screen.SETTINGS),
            PassageCurseur.ENTREES
        )
    }
}
