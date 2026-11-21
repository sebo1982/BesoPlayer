package com.example.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 21/11/2026 : les codes QR (jumelage BesoLink, Trakt) étaient demandés à api.qrserver.com,
 * qui recevait l'adresse locale, le port et le modèle de la télé, ou le code d'activation Trakt.
 * Ils sont maintenant fabriqués sur l'appareil par CodeQr.
 */
class CodeQrTest {

    private val jumelage = "besolink://sync?ip=192.168.1.142&port=8765&name=BRAVIA 4K GB ATV3"
    private val m = CodeQr.MARGE

    /** Côté du code sans sa marge. */
    private fun cote(g: Array<BooleanArray>) = g.size - 2 * m

    private fun module(g: Array<BooleanArray>, x: Int, y: Int) = g[y + m][x + m]

    /** Carré de repère 7 x 7 dont le coin haut gauche est en (x0, y0), coordonnées sans la marge. */
    private fun estUnRepere(g: Array<BooleanArray>, x0: Int, y0: Int): Boolean {
        for (dy in 0 until 7) for (dx in 0 until 7) {
            val bord = dx == 0 || dy == 0 || dx == 6 || dy == 6
            val centre = dx in 2..4 && dy in 2..4
            if (module(g, x0 + dx, y0 + dy) != (bord || centre)) return false
        }
        return true
    }

    @Test
    fun grilleCarreeDeTailleNormale() {
        val g = CodeQr.grille(jumelage)
        g.forEach { assertEquals(g.size, it.size) }
        val c = cote(g)
        // Les codes QR font 21, 25, 29... modules de côté (4 x version + 17).
        assertTrue(c >= 21)
        assertEquals(0, (c - 17) % 4)
    }

    @Test
    fun margeClaireTout() {
        val g = CodeQr.grille(jumelage)
        val n = g.size
        for (i in 0 until n) for (k in 0 until m) {
            assertFalse(g[k][i]); assertFalse(g[n - 1 - k][i])
            assertFalse(g[i][k]); assertFalse(g[i][n - 1 - k])
        }
    }

    @Test
    fun troisReperesAuxBonsCoins() {
        val g = CodeQr.grille(jumelage)
        val c = cote(g)
        assertTrue(estUnRepere(g, 0, 0))
        assertTrue(estUnRepere(g, c - 7, 0))
        assertTrue(estUnRepere(g, 0, c - 7))
        // Pas de repère en bas à droite : l'image n'est ni tournée ni retournée.
        assertFalse(estUnRepere(g, c - 7, c - 7))
    }

    @Test
    fun lignesDeSynchronisationAlternees() {
        val g = CodeQr.grille(jumelage)
        val c = cote(g)
        for (i in 8..c - 9) {
            assertEquals(i % 2 == 0, module(g, i, 6))
            assertEquals(i % 2 == 0, module(g, 6, i))
        }
    }

    @Test
    fun memeTexteMemeCodeAutreTexteAutreCode() {
        val a = CodeQr.grille(jumelage)
        assertTrue(a.contentDeepEquals(CodeQr.grille(jumelage)))
        val b = CodeQr.grille(jumelage.replace("8765", "8766"))
        assertFalse(a.contentDeepEquals(b))
    }

    @Test
    fun adresseTraktAvecSonCode() {
        val g = CodeQr.grille("https://trakt.tv/activate?user_code=AB12CD34")
        val c = cote(g)
        assertTrue(estUnRepere(g, 0, 0))
        assertTrue(estUnRepere(g, c - 7, 0))
        assertTrue(estUnRepere(g, 0, c - 7))
    }

    @Test(expected = IllegalArgumentException::class)
    fun texteTropLongRefuse() {
        CodeQr.grille("x".repeat(3000))
    }
}
