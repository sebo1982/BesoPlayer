package be.sebo.besoplayer.util

import android.view.KeyEvent
import be.sebo.besoplayer.util.SautListe.Geste
import be.sebo.besoplayer.util.SautListe.Ligne
import be.sebo.besoplayer.util.SautListe.Saut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Barre de défilement de la télé et touches CH+ / CH- (03/12/2026) : sauter d'un écran de lignes au lieu d'une
 * ligne à la fois, sans jamais perdre la ligne visée de l'écran.
 */
class SautListeTest {

    @Test
    fun unEcranGardeUneLigneDeRepere() {
        assertEquals(9, SautListe.pas(10))
        assertEquals(1, SautListe.pas(1))
        assertEquals(1, SautListe.pas(0))
    }

    @Test
    fun versLeBasLaLigneViseeGardeSaPlace() {
        // Curseur sur la 3e ligne affichée (12, la liste commence à 10) : il reste 3e, neuf lignes plus bas
        assertEquals(Saut(cible = 21, premier = 19), SautListe.sauter(12, 10, 10, 100, sens = 1))
    }

    @Test
    fun versLeHautLaLigneViseeGardeSaPlace() {
        assertEquals(Saut(cible = 41, premier = 36), SautListe.sauter(50, 45, 10, 100, sens = -1))
    }

    @Test
    fun auBasDeLaListeOnSArreteSurLaDerniere() {
        assertEquals(Saut(cible = 99, premier = 90), SautListe.sauter(95, 90, 10, 100, sens = 1))
        // Déjà sur la dernière : rien ne bouge
        assertEquals(Saut(cible = 99, premier = 90), SautListe.sauter(99, 90, 10, 100, sens = 1))
    }

    @Test
    fun seulesLesLignesEntieresComptent() {
        // Liste des comptes de la Bravia (04/12) : lignes de 96 px tous les 106 px, vue de 0 à 849 px ;
        // la 9e ligne commence à 848 et dépasse d'un pixel : elle ne compte pas
        val lignes = (0 until 9).map { it * 106 to 96 }
        assertEquals(8, SautListe.entieres(lignes, 0, 849))
        // Première ligne à moitié remontée sous le haut de la vue : elle ne compte pas non plus
        val decalees = (0 until 9).map { it * 106 - 50 to 96 }
        assertEquals(7, SautListe.entieres(decalees, 0, 849))
        // Une seule ligne plus haute que la vue : on en compte quand même une, pour avancer
        assertEquals(1, SautListe.entieres(listOf(0 to 2000), 0, 849))
        assertEquals(1, SautListe.entieres(emptyList(), 0, 849))
    }

    @Test
    fun laLigneViseeResteALEcranEnFinDeListe() {
        // Le cas vu le 04/12 : 10 comptes, 8 lignes entières, curseur sur « Historique » (2e), saut vers le bas.
        // Avant : 9 lignes comptées (dont celle qui dépassait d'un pixel), premier = 1 et « King » (10e) hors écran.
        val vues = SautListe.entieres((0 until 9).map { it * 106 to 96 }, 0, 849)
        val premier = SautListe.sauter(depart = 1, premier = 0, visibles = vues, total = 10, sens = 1)
        assertEquals(Saut(cible = 8, premier = 2), premier)
        assertTrue(premier.cible - premier.premier in 0 until vues)
        // 2e saut : la dernière ligne, toujours parmi les 8 lignes entières affichées
        val second = SautListe.sauter(premier.cible, premier.premier, vues, 10, sens = 1)
        assertEquals(Saut(cible = 9, premier = 2), second)
        assertTrue(second.cible - second.premier in 0 until vues)
    }

    @Test
    fun enHautDeLaListeOnSArreteSurLaPremiere() {
        assertEquals(Saut(cible = 0, premier = 0), SautListe.sauter(3, 0, 10, 100, sens = -1))
    }

    @Test
    fun toucheTenueSauteDePlusieursEcrans() {
        assertEquals(Saut(cible = 27, premier = 27), SautListe.sauter(0, 0, 10, 1000, sens = 1, ecrans = 3))
        assertEquals(Saut(cible = 72, premier = 72), SautListe.sauter(0, 0, 10, 1000, sens = 1, ecrans = 8))
    }

    @Test
    fun laLigneViseeEstToujoursDansLaListeEtALEcran() {
        for (total in listOf(1, 5, 9, 37, 500, 5630)) for (visibles in listOf(1, 3, 10, 14)) {
            val premierMax = (total - visibles).coerceAtLeast(0)
            for (premier in setOf(0, premierMax / 2, premierMax)) for (place in 0 until minOf(visibles, total)) {
                val depart = premier + place
                if (depart >= total) continue
                for (sens in listOf(-1, 1)) for (ecrans in listOf(1, 3, 8)) {
                    val s = SautListe.sauter(depart, premier, visibles, total, sens, ecrans)
                    val contexte = "total=$total visibles=$visibles premier=$premier depart=$depart sens=$sens ecrans=$ecrans -> $s"
                    assertTrue(contexte, s.cible in 0 until total)
                    assertTrue(contexte, s.premier in 0..premierMax)
                    assertTrue(contexte, s.cible >= s.premier && s.cible < s.premier + visibles)
                    // Le saut va toujours dans le bon sens (ou ne bouge pas au bout)
                    assertTrue(contexte, if (sens > 0) s.cible >= depart else s.cible <= depart)
                }
            }
        }
    }

    @Test
    fun listeVideSansPlantage() {
        assertEquals(Saut(0, 0), SautListe.sauter(5, 0, 10, 0, sens = 1))
    }

    @Test
    fun plusLAppuiDurePlusLeSautVaLoin() {
        assertEquals(1, SautListe.ecransParSaut(0))
        assertEquals(1, SautListe.ecransParSaut(1_499))
        assertEquals(3, SautListe.ecransParSaut(1_500))
        assertEquals(3, SautListe.ecransParSaut(2_999))
        assertEquals(8, SautListe.ecransParSaut(3_000))
    }

    @Test
    fun uneToucheTenueLaisseLeTempsDeDessiner() {
        assertTrue(SautListe.sautPermis(repetition = false, maintenant = 1_000, dernierSaut = 990))
        assertFalse(SautListe.sautPermis(repetition = true, maintenant = 1_050, dernierSaut = 1_000))
        assertTrue(SautListe.sautPermis(repetition = true, maintenant = 1_090, dernierSaut = 1_000))
    }

    @Test
    fun leRondSuitLaListe() {
        assertEquals(SautListe.Rond(0f, 0.1f), SautListe.rond(0f, 10f, 100))
        val bas = SautListe.rond(90f, 10f, 100)
        assertEquals(0.9f, bas.debut, 0.0001f)
        assertEquals(1f, bas.debut + bas.taille, 0.0001f)
        val milieu = SautListe.rond(45f, 10f, 100)
        assertEquals(0.45f, milieu.debut, 0.0001f)
    }

    @Test
    fun leRondResteVisibleDansUneTresLongueListe() {
        val rond = SautListe.rond(0f, 10f, 59_000)
        assertEquals(0.06f, rond.taille, 0.0001f)
        val fin = SautListe.rond(58_990f, 10f, 59_000)
        assertEquals(1f, fin.debut + fin.taille, 0.0001f)
    }

    @Test
    fun listeQuiTientALEcranRondPlein() {
        assertEquals(SautListe.Rond(0f, 1f), SautListe.rond(0f, 10f, 8))
        assertEquals(SautListe.Rond(0f, 1f), SautListe.rond(0f, 0f, 0))
    }

    @Test
    fun positionAvecChiffresGroupes() {
        val nbsp = ' '
        assertEquals("1 / 5", SautListe.position(0, 5))
        assertEquals("1${nbsp}240 / 5${nbsp}630", SautListe.position(1_239, 5_630))
        assertEquals("999 / 1${nbsp}000", SautListe.position(998, 1_000))
        assertEquals("1${nbsp}000${nbsp}000 / 1${nbsp}000${nbsp}000", SautListe.position(999_999, 1_000_000))
    }

    @Test
    fun toucheChEnHautRemonteChEnBasDescend() {
        assertEquals(-1, SautListe.sensDeTouche(KeyEvent.KEYCODE_CHANNEL_UP))
        assertEquals(1, SautListe.sensDeTouche(KeyEvent.KEYCODE_CHANNEL_DOWN))
        assertEquals(-1, SautListe.sensDeTouche(KeyEvent.KEYCODE_PAGE_UP))
        assertEquals(1, SautListe.sensDeTouche(KeyEvent.KEYCODE_PAGE_DOWN))
        assertNull(SautListe.sensDeTouche(KeyEvent.KEYCODE_DPAD_UP))
        assertNull(SautListe.sensDeTouche(KeyEvent.KEYCODE_MEDIA_NEXT))
    }

    @Test
    fun gestesDeLaBarre() {
        assertEquals(Geste.MONTER, SautListe.gesteBarre(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(Geste.DESCENDRE, SautListe.gesteBarre(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(Geste.MONTER, SautListe.gesteBarre(KeyEvent.KEYCODE_CHANNEL_UP))
        assertEquals(Geste.DESCENDRE, SautListe.gesteBarre(KeyEvent.KEYCODE_CHANNEL_DOWN))
        assertEquals(Geste.POSER, SautListe.gesteBarre(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(Geste.POSER, SautListe.gesteBarre(KeyEvent.KEYCODE_ENTER))
        assertEquals(Geste.POSER, SautListe.gesteBarre(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(Geste.ANNULER, SautListe.gesteBarre(KeyEvent.KEYCODE_BACK))
        // Droite, menu et touches de lecture suivent leur chemin habituel
        assertEquals(Geste.AUTRE, SautListe.gesteBarre(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(Geste.AUTRE, SautListe.gesteBarre(KeyEvent.KEYCODE_MENU))
        assertEquals(Geste.AUTRE, SautListe.gesteBarre(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }

    @Test
    fun lignesDUneListeAPlat() {
        // 2 dossiers puis 3 éléments (dossier ouvert ou recherche)
        assertEquals(Ligne.Dossier(0), SautListe.ligne(0, 2, aPlat = 3, affiches = emptyList()))
        assertEquals(Ligne.Dossier(1), SautListe.ligne(1, 2, aPlat = 3, affiches = emptyList()))
        assertEquals(Ligne.Element(-1, 0), SautListe.ligne(2, 2, aPlat = 3, affiches = emptyList()))
        assertEquals(Ligne.Element(-1, 2), SautListe.ligne(4, 2, aPlat = 3, affiches = emptyList()))
        assertNull(SautListe.ligne(5, 2, aPlat = 3, affiches = emptyList()))
        assertNull(SautListe.ligne(-1, 2, aPlat = 3, affiches = emptyList()))
    }

    @Test
    fun lignesDeGroupesOuvertsEtFermes() {
        // Groupe 0 ouvert (2 éléments), groupe 1 fermé, groupe 2 ouvert (1 élément)
        val affiches = listOf(2, 0, 1)
        assertEquals(Ligne.EnTete(0), SautListe.ligne(0, 0, null, affiches))
        assertEquals(Ligne.Element(0, 0), SautListe.ligne(1, 0, null, affiches))
        assertEquals(Ligne.Element(0, 1), SautListe.ligne(2, 0, null, affiches))
        assertEquals(Ligne.EnTete(1), SautListe.ligne(3, 0, null, affiches))
        assertEquals(Ligne.EnTete(2), SautListe.ligne(4, 0, null, affiches))
        assertEquals(Ligne.Element(2, 0), SautListe.ligne(5, 0, null, affiches))
        assertNull(SautListe.ligne(6, 0, null, affiches))
    }

    @Test
    fun dossiersPuisGroupes() {
        val affiches = listOf(1)
        assertEquals(Ligne.Dossier(0), SautListe.ligne(0, 1, null, affiches))
        assertEquals(Ligne.EnTete(0), SautListe.ligne(1, 1, null, affiches))
        assertEquals(Ligne.Element(0, 0), SautListe.ligne(2, 1, null, affiches))
        assertNull(SautListe.ligne(3, 1, null, affiches))
    }
}
