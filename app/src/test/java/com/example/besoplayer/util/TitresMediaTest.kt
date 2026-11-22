package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fige les identifiants de progression et les titres affichés.
 * Si un de ces tests échoue après une retouche de TitresMedia, la progression déjà enregistrée
 * des films ou des épisodes serait perdue : corriger le code, pas le test.
 */
class TitresMediaTest {

    private val live = "http://h/live/u/p/1.ts"
    private val film = "http://h/movie/u/p/2.mkv"
    private val serie = "http://h/series/u/p/3.mkv"

    // --- Identifiants de progression ---

    @Test
    fun filmSansIdentifiantOfficiel() {
        val item = PlaylistItem(title = "FR - Le Parrain 1972 1080p", url = film, id = "xt_vod_2")
        // Comportement historique : l'année reste dans le nom ET s'ajoute à la fin
        assertEquals("fingerprint_movie_le_parrain_1972_1972", TitresMedia.getUniversalId(item))
    }

    @Test
    fun filmSansAnnee() {
        val item = PlaylistItem(title = "Matrix", url = "http://h/x.mp4", group = "VOD", id = "m3u_1_abc")
        assertEquals("fingerprint_movie_matrix", TitresMedia.getUniversalId(item))
    }

    @Test
    fun filmAvecTmdbPuisImdb() {
        val base = PlaylistItem(title = "Matrix 1999", url = film, id = "xt_vod_3")
        assertEquals("tmdb_movie_603", TitresMedia.getUniversalId(base.copy(tmdbId = "603", imdbId = "tt0133093")))
        assertEquals("imdb_movie_tt0133093", TitresMedia.getUniversalId(base.copy(tmdbId = "0", imdbId = "tt0133093")))
    }

    @Test
    fun episodeAvecEtSansTmdb() {
        val item = PlaylistItem(title = "Breaking Bad S01E02", url = serie, id = "xt_ep_3")
        assertEquals("fingerprint_series_breaking_bad_s1_e2", TitresMedia.getUniversalId(item))
        assertEquals("tmdb_show_1396_s1_e2", TitresMedia.getUniversalId(item.copy(tmdbId = "1396")))
        assertEquals("fingerprint_series_breaking_bad_s1_e2", TitresMedia.getUniversalId(item.copy(tmdbId = "N/A")))
    }

    @Test
    fun episodeAvecIdentifiantDeSerieDuFournisseur() {
        val item = PlaylistItem(title = "Lost 2x05", url = serie, id = "stalker_series_5", seriesId = "info_38_12")
        assertEquals("fingerprint_series_id_38_s2_e5", TitresMedia.getUniversalId(item))
    }

    @Test
    fun saisonDeLElementPrioritaireSurLeTitre() {
        val item = PlaylistItem(title = "Lost 2x05", url = serie, id = "stalker_series_5", seasonNumber = "03")
        assertEquals("fingerprint_series_lost_s3_e5", TitresMedia.getUniversalId(item))
    }

    @Test
    fun chaineEnDirectGardeSonIdentifiant() {
        val item = PlaylistItem(title = "TF1 HD", url = live, group = "France", id = "m3u_1_abc")
        assertEquals("m3u_1_abc", TitresMedia.getUniversalId(item))
        assertTrue(TitresMedia.isTvChannel(item))
    }

    // --- Lecture des titres ---

    @Test
    fun nettoyageDuTitre() {
        assertEquals("Le Parrain 1972", TitresMedia.cleanTitle("FR - Le Parrain 1972 1080p"))
        assertEquals("Breaking Bad", TitresMedia.cleanTitle("Breaking.Bad.S01E02.720p"))
        assertEquals("Dune (2021)", TitresMedia.cleanTitle("Dune (2021) [MULTI]"))
    }

    @Test
    fun saisonLueDansLeTitreLeGroupePuisLIdentifiant() {
        assertEquals("01", TitresMedia.parseSeasonNumber("Breaking Bad S01E02"))
        assertEquals("2", TitresMedia.parseSeasonNumber("Lost 2x05"))
        assertEquals("3", TitresMedia.parseSeasonNumber("Episode 4", "Saison 3", null))
        assertEquals("4", TitresMedia.parseSeasonNumber("Pilot", null, "xt_season_4_x"))
        assertNull(TitresMedia.parseSeasonNumber("Pilot", "123", null))
    }

    @Test
    fun triSaisonsOrdreDecroissant() {
        val s1 = PlaylistItem(title = "Saison 1", seasonNumber = "1", id = "s_1", url = "folder://1")
        val s2 = PlaylistItem(title = "Saison 2", seasonNumber = "2", id = "s_2", url = "folder://2")
        val s11 = PlaylistItem(title = "Saison 11", seasonNumber = "11", id = "s_11", url = "folder://11")
        val s6 = PlaylistItem(title = "Star Academy S06", id = "s_6", url = "folder://6")

        val seasons = listOf(s1, s2, s11, s6)
        val sorted = seasons.sortedWith(compareByDescending<PlaylistItem> { TitresMedia.parseSeasonSortKey(it) }.thenByDescending { it.title })

        assertEquals(listOf(s11, s6, s2, s1), sorted)
    }

    @Test
    fun episodeLuDansLeTitre() {
        assertEquals("02", TitresMedia.parseEpisodeNumber("Breaking Bad S01E02"))
        assertEquals("05", TitresMedia.parseEpisodeNumber("Lost 2x05"))
        assertEquals("12", TitresMedia.parseEpisodeNumber("Episode 12"))
        assertEquals("7", TitresMedia.parseEpisodeNumber("Some Show 2019 Part 7 (1080)"))
        assertEquals("1", TitresMedia.parseEpisodeNumber("Pilot"))
    }

    @Test
    fun titresAffiches() {
        assertEquals("Breaking Bad S01 E02",
            TitresMedia.getFormattedTitleForItem(PlaylistItem(title = "Breaking Bad S01E02", url = serie, id = "xt_ep_3")))
        assertEquals("Le Parrain 1972",
            TitresMedia.getFormattedTitleForItem(PlaylistItem(title = "FR - Le Parrain 1972 1080p", url = film, id = "xt_vod_2")))
        assertEquals("TF1 HD",
            TitresMedia.getFormattedTitleForItem(PlaylistItem(title = "TF1 HD", url = live, id = "m3u_1_abc")))
        assertEquals("Eden (2025)",
            TitresMedia.getFormattedTitleForItem(PlaylistItem(title = "Eden.2025.Multi.WEBRIP.mp4", url = "content://media/1", id = "local_1")))
    }

    // --- Année des séries (22/11/2026 : « MobLand (2025) (2025) S02 E09 » sur le téléphone) ---

    private val mobland = PlaylistItem(title = "MobLand (2025) S02E09", url = serie, id = "xt_ep_9", seriesTitle = "MobLand (2025)")

    @Test
    fun anneeUneSeuleFoisPourUneSerie() {
        // Nom du fournisseur avec son année, ou nom lu dans le titre : une seule fois l'année
        assertEquals("MobLand (2025) S02 E09", TitresMedia.getFormattedTitleForItem(mobland))
        assertEquals("MobLand (2025) S02 E09", TitresMedia.getFormattedTitleForItem(mobland.copy(seriesTitle = null)))
        assertEquals("Doctor Who (2005) S13 E06",
            TitresMedia.getFormattedTitleForItem(PlaylistItem(title = "Doctor Who (2005) S13E06 [x265]", url = serie, id = "xt_ep_1")))
        // Nom sans année : l'année du titre s'ajoute toujours
        assertEquals("Dark (2017) S03 E08",
            TitresMedia.getFormattedTitleForItem(PlaylistItem(title = "Dark (2017) S03 E08", url = serie, id = "xt_ep_2", seriesTitle = "Dark")))
        // Nom fait d'une autre année : l'année de sortie reste, elle les distingue
        assertEquals("1923 (2022) S01 E01",
            TitresMedia.getFormattedTitleForItem(PlaylistItem(title = "1923 (2022) S01E01", url = serie, id = "xt_ep_3", seriesTitle = "1923")))
    }

    @Test
    fun titreDejaMisEnFormeInchange() {
        // L'historique garde le titre mis en forme au lancement ; à la relance, il est remis en forme
        val cas = listOf(
            mobland, mobland.copy(seriesTitle = null),
            PlaylistItem(title = "Doctor Who (2005) S13E06 [x265]", url = serie, id = "xt_ep_1"),
            PlaylistItem(title = "Dark (2017) S03 E08", url = serie, id = "xt_ep_2", seriesTitle = "Dark"),
            PlaylistItem(title = "Breaking Bad S01E02", url = serie, id = "xt_ep_3")
        )
        for (item in cas) {
            val une = TitresMedia.getFormattedTitleForItem(item)
            assertEquals("remise en forme de « $une »", une, TitresMedia.getFormattedTitleForItem(item.copy(title = une)))
        }
    }

    @Test
    fun progressionDeMoblandInchangee() {
        // Identifiant sous lequel la progression de MobLand S02E09 est déjà enregistrée : depuis la liste, et au
        // lancement (titre remplacé par le titre mis en forme, avant comme après la correction)
        val attendu = "fingerprint_series_mobland_(2025)_s2_e9"
        assertEquals(attendu, TitresMedia.getUniversalId(mobland))
        assertEquals(attendu, TitresMedia.getUniversalId(mobland.copy(title = "MobLand (2025) (2025) S02 E09", seasonNumber = "02")))
        assertEquals(attendu, TitresMedia.getUniversalId(mobland.copy(title = TitresMedia.getFormattedTitleForItem(mobland), seasonNumber = "02")))
    }

    @Test
    fun saisonVideNePlantePlus() {
        // Titre sans saison lisible et numéro de saison vide : plantage à la mise en forme avant le 22/11/2026
        val episode = PlaylistItem(title = "Pilot", url = serie, id = "xt_ep_5", seasonNumber = "")
        assertEquals("Pilot S01 E01", TitresMedia.getFormattedTitleForItem(episode))
        // Même titre qu'avec une saison faite d'espaces, déjà traitée comme illisible
        assertEquals(TitresMedia.getFormattedTitleForItem(episode.copy(seasonNumber = " ")), TitresMedia.getFormattedTitleForItem(episode))
        // L'identifiant de progression ne bouge pas (une saison vide y comptait déjà pour absente)
        assertEquals("fingerprint_series_pilot_s1_e1", TitresMedia.getUniversalId(episode))
        // Un identifiant qui finit par « _season_ » ne donne plus de saison vide
        assertNull(TitresMedia.parseSeasonNumber("Pilot", null, "series_88_season_"))
        assertEquals("2", TitresMedia.parseSeasonNumber("Pilot", null, "series_88_season_2"))
    }

    // --- Classement ---

    @Test
    fun classementFilmSerieEpisode() {
        val episode = PlaylistItem(title = "Breaking Bad S01E02", url = serie, id = "xt_ep_3")
        assertTrue(TitresMedia.isEpisode(episode))
        assertFalse(TitresMedia.isSeriesItem(episode))
        assertTrue(TitresMedia.isMovieItem(episode)) // un épisode se lit comme un film

        val dossierSerie = PlaylistItem(title = "Breaking Bad", url = "folder://x", id = "folder_series_info_9")
        assertTrue(TitresMedia.isSeriesItem(dossierSerie))
        assertFalse(TitresMedia.isEpisode(dossierSerie))
        assertFalse(TitresMedia.isMovieItem(dossierSerie))

        val videoDuTelephone = PlaylistItem(title = "VID_20240101.mp4", url = "content://media/1", id = "local_1")
        assertTrue(TitresMedia.isMovieItem(videoDuTelephone))
    }

    @Test
    fun guideDesProgrammesEtContenuAdulte() {
        assertEquals("canal+sport", TitresMedia.normalizeNameForEpg("[VIP] FR: Canal+ Sport"))
        assertTrue(TitresMedia.checkAdultKeywords("XXX Hot", null))
        assertFalse(TitresMedia.checkAdultKeywords("Arte", "Kids"))
    }

    @Test
    fun identifiantTechniqueDUnDossier() {
        assertEquals("345", TitresMedia.extractTechnicalId("folder_xtream_season_12_345_2", "folder_xtream_season_", 12))
        assertEquals("38_5", TitresMedia.extractTechnicalId("folder_series_info_1_38_5", "folder_series_info_", 1))
    }
}
