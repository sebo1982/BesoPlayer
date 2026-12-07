package be.sebo.besoplayer.viewmodel

import be.sebo.besoplayer.data.model.PlaylistItem
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Épinglés de l'accueil (07/12/2026) : leur fiche est gardée avec eux (numéro TheMovieDB, affiche, résumé, année, note,
 * et le film lui-même). Ils sont enregistrés en texte (Gson) et retirés par ce texte exact.
 */
class EpinglesAccueilTest {

    private val gson = Gson()

    @Test
    fun `un dossier épinglé avant garde exactement son texte enregistré`() {
        val ancien = """{"id":"folder_series_info_31_88","title":"|FR| Power  : Nemesis (MULTI)","screen":"SERIES","accountId":31}"""
        val lu = gson.fromJson(ancien, PinnedFolder::class.java)
        assertEquals("folder_series_info_31_88", lu.id)
        assertEquals(31L, lu.accountId)
        assertNull(lu.tmdbId)
        assertNull(lu.element)
        assertEquals(ancien, gson.toJson(lu))
    }

    @Test
    fun `une catégorie épinglée avant garde aussi son texte`() {
        val ancien = """{"id":"group_|FR| Sport","title":"|FR| Sport","screen":"CHANNELS","group":"|FR| Sport","accountId":12}"""
        assertEquals(ancien, gson.toJson(gson.fromJson(ancien, PinnedFolder::class.java)))
    }

    @Test
    fun `un film épinglé se relit à l'identique, fiche et film compris`() {
        val film = PlaylistItem(
            title = "|FR| Menu (2022)", url = "http://serveur/movie/u/p/42.mkv", id = "xtream_vod_12_42",
            logo = "http://img/menu.jpg", tmdbId = "593643", accountId = 12
        )
        val epingle = PinnedFolder(
            film.id, film.title, "MOVIES", null, 12,
            tmdbId = "593643", affiche = "http://img/menu.jpg", resume = "Un jeune couple se rend sur une île.",
            date = "2022-11-17", note = 7.2, element = film
        )
        val texte = gson.toJson(epingle)
        val relu = gson.fromJson(texte, PinnedFolder::class.java)
        assertEquals(epingle, relu)
        assertEquals(texte, gson.toJson(relu))
    }

    @Test
    fun `une radio à soi ou d'un compte est reconnue, un dossier de radios non`() {
        val f = be.sebo.besoplayer.util.FichesDossiers
        val aSoi = PlaylistItem(title = "Classic 21", url = "http://radio/classic21.mp3", id = "radio_3", group = "Mes Radios")
        val duCompte = PlaylistItem(title = "Nostalgie", url = "http://serveur/nostalgie", id = "m3u_31_88", isRadio = true, accountId = 31)
        val dossier = PlaylistItem(title = "Mes Radios", url = "folder://radio_group_Mes Radios", id = "folder_radio_Mes Radios", isRadio = true)
        val film = PlaylistItem(title = "|FR| Menu (2022)", url = "http://serveur/42.mkv", id = "xtream_vod_12_42", accountId = 12)
        assertTrue(f.estRadio(aSoi))
        assertTrue(f.radioASoi(aSoi))
        assertTrue(f.estRadio(duCompte))
        assertFalse(f.radioASoi(duCompte))
        assertFalse(f.estRadio(dossier))
        assertFalse(f.estRadio(film))
        assertFalse(f.estRadio(null))
    }

    @Test
    fun `une radio épinglée se relit à l'identique, logo et radio compris, sans compte`() {
        val radio = PlaylistItem(title = "Classic 21", url = "http://radio/classic21.mp3", id = "radio_3", logo = "http://img/c21.png", group = "Mes Radios")
        val epingle = PinnedFolder(radio.id, radio.title, "RADIO", radio.group, null, affiche = radio.logo, element = radio)
        val texte = gson.toJson(epingle)
        val relu = gson.fromJson(texte, PinnedFolder::class.java)
        assertEquals(epingle, relu)
        assertEquals(texte, gson.toJson(relu))
        assertNull(relu.accountId)
        assertTrue(be.sebo.besoplayer.util.FichesDossiers.estRadio(relu.element))
    }

    @Test
    fun `une série épinglée garde sa fiche sans le titre lui-même`() {
        val epingle = PinnedFolder(
            "folder_series_info_12_7", "|FR| Dexter: Resurrection (2025)", "SERIES", "Séries", 12,
            tmdbId = "259909", affiche = "http://img/dexter.jpg", resume = "Dexter se réveille à New York.",
            date = "2025-07-11", note = 8.1
        )
        val relu = gson.fromJson(gson.toJson(epingle), PinnedFolder::class.java)
        assertEquals(epingle, relu)
        assertNull(relu.element)
    }
}
