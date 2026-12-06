package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.ReglageNombre.Fleche
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Réglages chiffrés à la télécommande (07/12/2026) : le curseur glissant de Material 3 prenait les quatre flèches,
 * et on restait bloqué sur « Nombre d'épisodes consécutifs ».
 */
class ReglageNombreTest {

    @Test
    fun basEtHautLaissentPasserLeCurseur() {
        // Le défaut signalé : bas diminuait le nombre au lieu de descendre
        assertNull(ReglageNombre.apresFleche(Fleche.BAS, valeur = 3, min = 0, max = 10))
        assertNull(ReglageNombre.apresFleche(Fleche.HAUT, valeur = 3, min = 0, max = 10))
        assertNull(ReglageNombre.apresFleche(Fleche.BAS, valeur = 0, min = 0, max = 10))
        assertNull(ReglageNombre.apresFleche(Fleche.HAUT, valeur = 10, min = 0, max = 10))
    }

    @Test
    fun gaucheEtDroiteChangentDUnPas() {
        assertEquals(2, ReglageNombre.apresFleche(Fleche.GAUCHE, valeur = 3, min = 0, max = 10))
        assertEquals(4, ReglageNombre.apresFleche(Fleche.DROITE, valeur = 3, min = 0, max = 10))
    }

    @Test
    fun auxBornesLaFlecheResteAuReglage() {
        // Gauche sur « Illimité » (0) : prise, la valeur ne bouge pas, le curseur ne saute pas dans le menu
        assertEquals(0, ReglageNombre.apresFleche(Fleche.GAUCHE, valeur = 0, min = 0, max = 10))
        assertEquals(10, ReglageNombre.apresFleche(Fleche.DROITE, valeur = 10, min = 0, max = 10))
    }

    @Test
    fun minuterieParPasDeCinq() {
        assertEquals(5, ReglageNombre.apresFleche(Fleche.DROITE, valeur = 0, min = 0, max = 120, pas = 5))
        assertEquals(0, ReglageNombre.apresFleche(Fleche.GAUCHE, valeur = 5, min = 0, max = 120, pas = 5))
        assertEquals(120, ReglageNombre.apresFleche(Fleche.DROITE, valeur = 115, min = 0, max = 120, pas = 5))
        assertEquals(120, ReglageNombre.apresFleche(Fleche.DROITE, valeur = 120, min = 0, max = 120, pas = 5))
    }

    @Test
    fun valeurHorsDuPasSeRecaleDansLeSensDeLaFleche() {
        assertEquals(5, ReglageNombre.apresFleche(Fleche.GAUCHE, valeur = 7, min = 0, max = 120, pas = 5))
        assertEquals(10, ReglageNombre.apresFleche(Fleche.DROITE, valeur = 7, min = 0, max = 120, pas = 5))
    }

    @Test
    fun valeurHorsBornesRevientDedans() {
        // Une valeur enregistrée hors des bornes (ancienne version) ne fait pas sortir du réglage
        assertEquals(9, ReglageNombre.apresFleche(Fleche.GAUCHE, valeur = 15, min = 0, max = 10))
        assertEquals(1, ReglageNombre.apresFleche(Fleche.DROITE, valeur = -3, min = 0, max = 10))
    }

    @Test
    fun bornesQuiNeCommencentPasAZero() {
        assertEquals(1, ReglageNombre.apresFleche(Fleche.GAUCHE, valeur = 1, min = 1, max = 5))
        assertEquals(2, ReglageNombre.apresFleche(Fleche.DROITE, valeur = 1, min = 1, max = 5))
    }

    @Test
    fun flechesVisiblesSelonLesBornes() {
        assertFalse(ReglageNombre.peutDiminuer(0, min = 0))
        assertTrue(ReglageNombre.peutAugmenter(0, max = 10))
        assertTrue(ReglageNombre.peutDiminuer(10, min = 0))
        assertFalse(ReglageNombre.peutAugmenter(10, max = 10))
    }
}
