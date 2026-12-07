package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrdreSaisonsTest {
    private fun saison(titre: String, numero: String?, id: String = "s_$titre") =
        PlaylistItem(title = titre, seasonNumber = numero, id = id, url = "folder://$titre")

    @Test
    fun stalkerAvecLeMemeNumeroPourToutes() {
        // Avant le 07/12/2026 : numéro de la catégorie (ici 7) pour chaque saison = 9, 8, …, 2, 10, 1
        val saisons = (1..12).map { saison("Season $it", "7", "folder_series_episodes_x_index_${it - 1}_7") }.shuffled()
        val triees = saisons.sortedWith(OrdreSaisons.plusRecenteDabord).map { it.title }
        assertEquals((12 downTo 1).map { "Season $it" }, triees)
    }

    @Test
    fun numerosDuServeurDuPlusRecentAuPlusAncien() {
        val saisons = listOf(saison("Season 2", "2"), saison("Season 10", "10"), saison("Season 1", "1"), saison("Season 3", "3"))
        assertEquals(listOf("Season 10", "Season 3", "Season 2", "Season 1"), saisons.sortedWith(OrdreSaisons.plusRecenteDabord).map { it.title })
    }

    @Test
    fun nomsSansNumeroSuiventLeNumeroDeSaison() {
        val saisons = listOf(saison("La fuite", "1"), saison("Le retour", "3"), saison("Le piège", "2"))
        assertEquals(listOf("Le retour", "Le piège", "La fuite"), saisons.sortedWith(OrdreSaisons.plusRecenteDabord).map { it.title })
    }

    @Test
    fun egaliteDansLOrdreNaturel() {
        val saisons = listOf(saison("Partie 2", "5"), saison("Partie 10", "5"), saison("Partie 1", "5"))
        assertEquals(listOf("Partie 10", "Partie 2", "Partie 1"), saisons.sortedWith(OrdreSaisons.plusRecenteDabord).map { it.title })
    }

    @Test
    fun ordreDeVisionnageALEnvers() {
        val saisons = (1..12).map { saison("Season $it", "7") }.shuffled()
        assertEquals((1..12).map { "Season $it" }, saisons.sortedWith(OrdreSaisons.plusAncienneDabord).map { it.title })
    }

    @Test
    fun numeroDuNom() {
        assertEquals(10, OrdreSaisons.numeroDuNom("Season 10"))
        assertEquals(2, OrdreSaisons.numeroDuNom("S02"))
        assertEquals(3, OrdreSaisons.numeroDuNom("Saison 3"))
        assertEquals(4, OrdreSaisons.numeroDuNom("Partie 4"))
        assertNull(OrdreSaisons.numeroDuNom("Specials"))
    }

    @Test
    fun nomNaturel() {
        val noms = listOf("Saison 10", "saison 2", "Saison 1", "Épisodes")
        assertEquals(listOf("Saison 1", "saison 2", "Saison 10", "Épisodes"), noms.sortedWith(OrdreSaisons.nomNaturel))
    }
}
