package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InfosFicheTest {
    @Test
    fun uneSaisonAuSingulier() {
        assertEquals("1 saison • 6 épisodes", InfosFiche.saisonsEtEpisodes(1, 6))
    }

    @Test
    fun plusieursSaisonsAuPluriel() {
        assertEquals("3 saisons • 24 épisodes", InfosFiche.saisonsEtEpisodes(3, 24))
    }

    @Test
    fun unEpisodeAuSingulier() {
        assertEquals("2 saisons • 1 épisode", InfosFiche.saisonsEtEpisodes(2, 1))
    }

    @Test
    fun episodesPasEncoreCharges() {
        assertEquals("2 saisons", InfosFiche.saisonsEtEpisodes(2, 0))
        assertEquals("1 saison", InfosFiche.saisonsEtEpisodes(1, 0))
    }

    @Test
    fun seasonDevientSaison() {
        assertEquals("Saison 1", InfosFiche.nomSaison("Season 1"))
        assertEquals("Saison 12", InfosFiche.nomSaison("season 12"))
        assertEquals("Saison 1", InfosFiche.nomSaison("Season 01"))
        assertEquals("Saison 0", InfosFiche.nomSaison("Season 0"))
        assertEquals("Saison 2 - Partie 1", InfosFiche.nomSaison("Season 2 - Partie 1"))
    }

    @Test
    fun specialsEnFrancais() {
        assertEquals("Épisodes spéciaux", InfosFiche.nomSaison("Specials"))
        assertEquals("Épisodes spéciaux", InfosFiche.nomSaison("Special"))
    }

    @Test
    fun autresNomsGardes() {
        assertEquals("Saison 3", InfosFiche.nomSaison("Saison 3"))
        assertEquals("Partie 2", InfosFiche.nomSaison("Partie 2"))
        assertEquals("Seasons", InfosFiche.nomSaison("Seasons"))
        assertEquals("Épisodes", InfosFiche.nomSaison("Épisodes"))
    }

    @Test
    fun seriesDeTousLesComptesReconnues() {
        // Xtream, M3U, TheMovieDB, et une série rangée sous « Séries » (cas de la série Stalker du 07/12/2026)
        assertTrue(InfosFiche.estSerie(PlaylistItem(title = "Orgueil et Préjugés", id = "folder_series_info_26_123", url = "folder://x")))
        assertTrue(InfosFiche.estSerie(PlaylistItem(title = "Dark", id = "folder_m3u_series_name_4_Dark", url = "folder://dark")))
        assertTrue(InfosFiche.estSerie(PlaylistItem(title = "The Pitt", id = "tmdb_show_250307", url = "tmdb://tv/250307")))
        assertTrue(InfosFiche.estSerie(PlaylistItem(title = "Les Emmerdeurs HD (2018)", id = "stalker_9_abc", url = "folder://abc", group = "Séries")))
    }

    @Test
    fun filmsEtEpisodesPasDesSeries() {
        assertFalse(InfosFiche.estSerie(PlaylistItem(title = "Dune", id = "xtream_vod_26_55", url = "http://x/movie/u/p/55.mkv", group = "FILMS")))
        assertFalse(InfosFiche.estSerie(PlaylistItem(title = "Dark S01E01", id = "xtream_series_ep_26_9", url = "http://x/series/u/p/9.mkv")))
    }

    @Test
    fun serieEnChargementDejaDessineeEnSerie() {
        // Le cas filmé le 07/12/2026 : saisons pas encore là, série en chargement = fiche de série, plus de « REGARDER »
        assertTrue(InfosFiche.ficheDeSerie(saisonsPresentes = false, saisonsEnChargement = true, estSerie = true))
        assertTrue(InfosFiche.ficheDeSerie(saisonsPresentes = true, saisonsEnChargement = false, estSerie = true))
        assertTrue(InfosFiche.ficheDeSerie(saisonsPresentes = true, saisonsEnChargement = true, estSerie = true))
    }

    @Test
    fun filmEnChargementGardeLaFicheDUnFilm() {
        // showMediaDetail marque toute fiche « en chargement », films compris
        assertFalse(InfosFiche.ficheDeSerie(saisonsPresentes = false, saisonsEnChargement = true, estSerie = false))
        assertFalse(InfosFiche.ficheDeSerie(saisonsPresentes = false, saisonsEnChargement = false, estSerie = false))
        // Série dont les saisons n'ont pas pu être lues : comme avant
        assertFalse(InfosFiche.ficheDeSerie(saisonsPresentes = false, saisonsEnChargement = false, estSerie = true))
    }
}
