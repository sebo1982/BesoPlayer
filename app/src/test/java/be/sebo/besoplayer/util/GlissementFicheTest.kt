package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Test

class GlissementFicheTest {
    private fun d(offset: Float, size: Float, container: Float, glisse: Float) =
        GlissementFiche.auPlusPresDuHaut(offset, size, container, glisse)

    @Test
    fun arriveeBoutonVisibleRienNeGlisse() {
        // Bouton Visionner sous le synopsis, entier dans la liste : la liste reste en haut
        assertEquals(0f, d(offset = 592f, size = 128f, container = 776f, glisse = 0f), 0.001f)
    }

    @Test
    fun retourVersLeHautApresLesSaisons() {
        // La liste avait glissé de 300 px (saisons au tiers) : revenir sur Visionner la ramène tout en haut
        assertEquals(-300f, d(offset = 292f, size = 128f, container = 776f, glisse = 300f), 0.001f)
    }

    @Test
    fun boutonQuiDepasseGlisseJusteAssez() {
        // Titre sur 2 lignes, liste plus courte : le bouton dépasse de 24 px, on glisse de 24 px seulement
        assertEquals(24f, d(offset = 592f, size = 128f, container = 696f, glisse = 0f), 0.001f)
    }

    @Test
    fun elementPlusGrandQueLaListeAligneParSonHaut() {
        assertEquals(0f, d(offset = 0f, size = 1000f, container = 776f, glisse = 0f), 0.001f)
        assertEquals(200f, d(offset = 200f, size = 1000f, container = 776f, glisse = 0f), 0.001f)
    }

    @Test
    fun calculStableImageParImage() {
        // À mi-chemin du glissement, la cible ne bouge pas : il reste exactement le chemin restant
        val total = d(offset = 292f, size = 128f, container = 776f, glisse = 300f)
        val miChemin = d(offset = 442f, size = 128f, container = 776f, glisse = 150f)
        assertEquals(total / 2f, miChemin, 0.001f)
    }
}
