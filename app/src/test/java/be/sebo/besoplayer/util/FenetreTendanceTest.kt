package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bulle des tendances (télé, 07/12/2026) : collée à l'affiche, pointe vers elle, au-dessus de la rangée, étendue vers le
 * milieu de l'écran ; année, note et comptes, seulement ce qui est connu.
 */
class FenetreTendanceTest {

    // Accueil de 1760 x 1000 pixels, bulle de 800 x 280 (pointe comprise), marge 24, écart 4, pointe à 52 des bords
    private fun placer(g: Int, d: Int, haut: Int, bas: Int, largeurZone: Int = 1760, hauteurZone: Int = 1000) =
        FenetreTendance.placer(largeurZone, hauteurZone, g, d, haut, bas, 800, 280, 24, 4, 52)

    @Test
    fun `carte à gauche, bulle qui part de son bord vers la droite, juste au-dessus, pointe en bas sur son milieu`() {
        val p = placer(200, 476, 400, 900)
        assertEquals(200, p.x)
        assertEquals(400 - 4 - 280, p.y)
        assertEquals(338 - 200, p.pointeX)
        assertTrue(p.pointeEnBas)
    }

    @Test
    fun `carte à droite, bulle qui finit à son bord droit, pointe sur son milieu`() {
        val p = placer(1400, 1676, 400, 900)
        assertEquals(1676 - 800, p.x)
        assertEquals(1538 - (1676 - 800), p.pointeX)
    }

    @Test
    fun `carte au bord droit, bulle gardée dans l'écran, pointe toujours sur la carte`() {
        val p = placer(1500, 1776, 400, 900)
        assertEquals(1760 - 800 - 24, p.x)
        assertEquals(1638 - (1760 - 800 - 24), p.pointeX)
    }

    @Test
    fun `carte au bord gauche, bulle gardée à la marge`() {
        val p = placer(0, 276, 400, 900)
        assertEquals(24, p.x)
        assertEquals(138 - 24, p.pointeX)
    }

    @Test
    fun `pointe jamais dans les coins arrondis`() {
        assertEquals(52, placer(10, 40, 400, 900).pointeX)
    }

    @Test
    fun `pas de place au-dessus, alors juste en dessous, pointe en haut`() {
        val p = placer(200, 476, 200, 600)
        assertEquals(600 + 4, p.y)
        assertFalse(p.pointeEnBas)
    }

    @Test
    fun `ni au-dessus ni en dessous, alors tout en haut, pointe en bas`() {
        val p = placer(200, 476, 200, 800)
        assertEquals(0, p.y)
        assertTrue(p.pointeEnBas)
    }

    @Test
    fun `accueil plus étroit que la bulle, collée au bord, jamais dehors`() {
        val p = placer(100, 340, 400, 900, largeurZone = 700)
        assertEquals(0, p.x)
        assertEquals(220, p.pointeX)
    }

    @Test
    fun `affiche visible d'une carte agrandie, sans la marge de la carte`() {
        // Carte de 240 x 408 pixels (120 dp sur la Bravia), marge 8, affiche 224 x 336, agrandie de 1,15
        val b = FenetreTendance.afficheVisible(1000f, 500f, 1240f, 908f, 8f)
        // Centre (1120, 704) ; haut de l'affiche à 508, soit 704 - 196 x 1,15 = 478,6
        assertEquals(479, b.haut)
        assertEquals(Math.round(704 + (844 - 704) * 1.15f), b.bas)
        assertEquals(Math.round(1120 - 112 * 1.15f), b.gauche)
        assertEquals(Math.round(1120 + 112 * 1.15f), b.droite)
        // Avant le 07/12 22:29 : haut de la carte entière agrandie = 469, soit 10 pixels (5 dp) trop haut
        assertTrue(b.haut > Math.round(704 - 204 * 1.15f))
    }

    @Test
    fun `sans agrandissement, l'affiche est la carte moins sa marge`() {
        val b = FenetreTendance.afficheVisible(0f, 0f, 100f, 200f, 5f, proportion = 0.5f, echelle = 1f)
        assertEquals(FenetreTendance.Bords(5, 5, 95, 185), b)
    }

    @Test
    fun `affiche plus haute que la carte, bornée à la carte`() {
        val b = FenetreTendance.afficheVisible(0f, 0f, 100f, 100f, 0f, proportion = 0.5f, echelle = 1f)
        assertEquals(100, b.bas)
    }

    @Test
    fun `année et note, seulement ce qui est connu`() {
        assertEquals("2026 · ★ 7,8", FenetreTendance.infos("2026-11-20", 7.83))
        assertEquals("2025", FenetreTendance.infos("2025-01-01", 0.0))
        assertEquals("★ 6,0", FenetreTendance.infos(null, 6.0))
        assertEquals("", FenetreTendance.infos("", null))
    }

    @Test
    fun `les comptes trouvés, jamais « absent »`() {
        assertEquals("", FenetreTendance.comptes(emptyList()))
        assertEquals("Sur Prime", FenetreTendance.comptes(listOf("Prime")))
        assertEquals("Sur Prime et Test", FenetreTendance.comptes(listOf("Prime", "Test", "Prime")))
        assertEquals("Sur Prime, Test +2", FenetreTendance.comptes(listOf("Prime", "Test", "1Screen", "Digital +")))
    }
}
