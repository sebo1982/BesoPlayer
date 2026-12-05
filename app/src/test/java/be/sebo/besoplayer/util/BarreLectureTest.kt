package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Barre de lecture discrète du téléphone (05/12/2026) : délai de 10 s, et une seule ligne « nom · émission »
 * au lieu du nom et de l'émission l'un sous l'autre.
 */
class BarreLectureTest {

    @Test
    fun laBarreSeCacheApres10Secondes() {
        assertEquals(10_000L, BarreLecture.DELAI_MASQUAGE_MS)
    }

    @Test
    fun chaineEtEmissionSurUneLigne() {
        val ligne = BarreLecture.ligne("TF1 HD", "Grands reportages")
        assertEquals("TF1 HD", ligne.titre)
        assertEquals("Grands reportages", ligne.emission)
        assertEquals("TF1 HD · Grands reportages", ligne.texte)
        assertFalse(ligne.vide)
    }

    @Test
    fun filmSansEmissionGardeSonTitreSeul() {
        val ligne = BarreLecture.ligne("Matrix (1999)", null)
        assertEquals("Matrix (1999)", ligne.titre)
        assertNull(ligne.emission)
        assertEquals("Matrix (1999)", ligne.texte)
    }

    @Test
    fun emissionVideOuEnBlancIgnoree() {
        assertNull(BarreLecture.ligne("TF1 HD", "").emission)
        assertNull(BarreLecture.ligne("TF1 HD", "   ").emission)
        assertEquals("TF1 HD", BarreLecture.ligne("TF1 HD", "  ").texte)
    }

    @Test
    fun emissionQuiRepeteLeNomDeLaChaineIgnoree() {
        val ligne = BarreLecture.ligne("TF1 HD", " tf1 hd ")
        assertNull(ligne.emission)
        assertEquals("TF1 HD", ligne.texte)
    }

    @Test
    fun espacesRetires() {
        val ligne = BarreLecture.ligne("  La Une HD ", "  Le 13h  ")
        assertEquals("La Une HD · Le 13h", ligne.texte)
    }

    @Test
    fun sansNomLEmissionPrendSaPlace() {
        val ligne = BarreLecture.ligne(null, "Grands reportages")
        assertEquals("Grands reportages", ligne.titre)
        assertNull(ligne.emission)
        assertFalse(ligne.vide)
    }

    @Test
    fun sansNomNiEmissionLaLigneEstVide() {
        assertTrue(BarreLecture.ligne(null, null).vide)
        assertTrue(BarreLecture.ligne("  ", "").vide)
        assertEquals("", BarreLecture.ligne(null, null).texte)
    }
}
