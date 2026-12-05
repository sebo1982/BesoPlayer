package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** Menu du haut du téléphone (05/12/2026) : discret seulement couché par-dessus la vidéo. */
class MenuHautTest {

    @Test
    fun telephoneDroitInchangeQuoiQuIlArrive() {
        assertEquals(MenuHaut.Style.NORMAL, MenuHaut.style(couche = false, listesVisibles = false, enLecture = true))
        assertEquals(MenuHaut.Style.NORMAL, MenuHaut.style(couche = false, listesVisibles = true, enLecture = true))
        assertEquals(MenuHaut.Style.NORMAL, MenuHaut.style(couche = false, listesVisibles = true, enLecture = false))
        assertEquals(MenuHaut.Style.NORMAL, MenuHaut.style(couche = false, listesVisibles = false, enLecture = false))
    }

    @Test
    fun coucheSurLaVideoDiscret() {
        assertEquals(MenuHaut.Style.DISCRET, MenuHaut.style(couche = true, listesVisibles = false, enLecture = true))
    }

    @Test
    fun coucheSurLesListesCompactAvecSonFond() {
        assertEquals(MenuHaut.Style.COMPACT, MenuHaut.style(couche = true, listesVisibles = true, enLecture = true))
        assertEquals(MenuHaut.Style.COMPACT, MenuHaut.style(couche = true, listesVisibles = true, enLecture = false))
    }

    @Test
    fun coucheSansRienQuiJoueCompact() {
        // Rien derrière le menu : pas de vidéo à dégager, le fond reste pour la lisibilité
        assertEquals(MenuHaut.Style.COMPACT, MenuHaut.style(couche = true, listesVisibles = false, enLecture = false))
    }
}
