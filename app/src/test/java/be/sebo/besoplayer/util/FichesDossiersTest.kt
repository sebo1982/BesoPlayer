package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dossiers épinglés de l'accueil (télé, 07/12/2026) : seules les séries ont une affiche et une bulle. */
class FichesDossiersTest {

    @Test
    fun `une série épinglée a une fiche, quel que soit son compte`() {
        assertTrue(FichesDossiers.aUneFiche("folder_series_info_26_4521"))
        assertTrue(FichesDossiers.aUneFiche("folder_series_info_1234_56"))
        assertTrue(FichesDossiers.aUneFiche("folder_m3u_series_name_-12_345"))
    }

    @Test
    fun `chaînes, catégories et saisons gardent leur icône`() {
        assertFalse(FichesDossiers.aUneFiche("group_|FR| Sport"))
        assertFalse(FichesDossiers.aUneFiche("folder_m3u_series_cat_88"))
        assertFalse(FichesDossiers.aUneFiche("folder_series_season_26_4521_1"))
        assertFalse(FichesDossiers.aUneFiche(""))
    }

    @Test
    fun `champs vides de la liste ignorés`() {
        assertNull(FichesDossiers.utile(null))
        assertNull(FichesDossiers.utile("  "))
        assertNull(FichesDossiers.utile("N/A"))
        assertNull(FichesDossiers.utile("null"))
        assertEquals("Un résumé", FichesDossiers.utile(" Un résumé "))
    }

    @Test
    fun `note lue sous ses différentes formes`() {
        assertEquals(7.8, FichesDossiers.note("7.8")!!, 0.001)
        assertEquals(7.8, FichesDossiers.note("7,8")!!, 0.001)
        assertEquals(7.8, FichesDossiers.note("7.8/10")!!, 0.001)
        assertNull(FichesDossiers.note("0"))
        assertNull(FichesDossiers.note("N/A"))
        assertNull(FichesDossiers.note("78"))
    }

    @Test
    fun `même série malgré le compte, la langue, MULTI et les espaces`() {
        assertTrue(FichesDossiers.memeSerie("|FR| Power  : Nemesis (MULTI)", "|FR| Power : Nemesis"))
        assertTrue(FichesDossiers.memeSerie("|FR| Power  : Nemesis (MULTI)", "[Prime] |FR| Power  : Nemesis (MULTI)"))
        assertTrue(FichesDossiers.memeSerie("FR | Dexter: Resurrection (2025)", "|FR| Dexter : Resurrection"))
        assertFalse(FichesDossiers.memeSerie("|FR| Power  : Nemesis (MULTI)", "|FR| Power (MULTI)"))
        assertFalse(FichesDossiers.memeSerie("|FR| Power  : Nemesis (MULTI)", null))
        assertFalse(FichesDossiers.memeSerie("", ""))
    }

    private fun episode(compte: Long?, serie: String?, nomSerie: String?, logo: String?, resume: String? = null) =
        be.sebo.besoplayer.data.model.PlaylistItem(
            title = "Épisode", url = "http://serveur/ep.mkv", id = "ep_${compte}_${serie}_$logo",
            logo = logo, plot = resume, seriesId = serie, seriesTitle = nomSerie, accountId = compte
        )

    @Test
    fun `historique, épisodes de la série du dossier, affiche en ligne d'abord`() {
        val historique = listOf(
            episode(31, "88", "|FR| Power : Nemesis", null, "Sans image"),
            episode(31, "88", "|FR| Power : Nemesis", "http://img/ep8.jpg", "Tariq et Tasha…"),
            episode(31, "12", "|FR| Dexter", "http://img/dexter.jpg"),
            episode(12, "88", "|FR| Autre série", "http://img/autre.jpg")
        )
        val vus = FichesDossiers.depuisHistorique(historique, "|FR| Power  : Nemesis (MULTI)", "88", 31)
        assertEquals(2, vus.size)
        assertEquals("http://img/ep8.jpg", vus.first().logo)
    }

    @Test
    fun `historique, un numéro de série seul ne suffit pas sans le même compte`() {
        val historique = listOf(episode(12, "88", "|FR| Autre série", "http://img/autre.jpg"))
        assertTrue(FichesDossiers.depuisHistorique(historique, "|FR| Power  : Nemesis (MULTI)", "88", 31).isEmpty())
        assertTrue(FichesDossiers.depuisHistorique(historique, "|FR| Power  : Nemesis (MULTI)", "88", null).isEmpty())
    }

    @Test
    fun `historique, compte inconnu, la série est retrouvée par son nom`() {
        val historique = listOf(episode(40, "5", "|FR| Power : Nemesis", "http://img/p.jpg"))
        assertEquals(1, FichesDossiers.depuisHistorique(historique, "|FR| Power  : Nemesis (MULTI)", null, null).size)
        assertTrue(FichesDossiers.depuisHistorique(historique, "|FR| Power  : Nemesis (MULTI)", "5", 31).isEmpty())
    }

    @Test
    fun `historique, un film épinglé retrouvé par son numéro ou son nom, jamais par un épisode`() {
        val vu = be.sebo.besoplayer.data.model.PlaylistItem(
            title = "|FR| Menu (2022)", url = "http://serveur/42.mkv", id = "xtream_vod_12_42",
            logo = "http://img/menu.jpg", accountId = 12
        )
        val ep = episode(12, "5", "|FR| Menu", "http://img/ep.jpg")
        assertEquals(listOf(vu), FichesDossiers.depuisHistorique(listOf(ep, vu), "Menu", null, 12, "xtream_vod_12_42"))
        assertEquals(listOf(vu), FichesDossiers.depuisHistorique(listOf(ep, vu), "|FR| Menu (2022)", null, 12, "autre"))
        assertTrue(FichesDossiers.depuisHistorique(listOf(ep, vu), "|FR| Menu (2022)", null, 31, "xtream_vod_12_42").isEmpty())
    }

    @Test
    fun `numéro TheMovieDB utilisable seulement`() {
        assertEquals("12345", FichesDossiers.numeroTmdb("12345"))
        assertEquals("12345", FichesDossiers.numeroTmdb("12345.0"))
        assertNull(FichesDossiers.numeroTmdb("0"))
        assertNull(FichesDossiers.numeroTmdb("0.0"))
        assertNull(FichesDossiers.numeroTmdb("tt123"))
        assertNull(FichesDossiers.numeroTmdb(null))
    }
}
