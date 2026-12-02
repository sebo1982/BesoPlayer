package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.ui.WatchStatus
import be.sebo.besoplayer.ui.getSeriesWatchStatus
import be.sebo.besoplayer.ui.getWatchStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Marquer « vu » ou « non vu » depuis le menu de l'appui long (demande de Sébastien, 01/12/2026). */
class MarquageVuTest {
    private fun ep(s: Int, e: Int, serie: String? = "Vigil") = PlaylistItem(
        title = "Vigil S0${s}E0$e", url = "http://x/series/u/p/$s$e.mkv", id = "xtream_ep_3_$s$e",
        seriesTitle = serie, seasonNumber = "$s"
    )
    private val e11 = ep(1, 1)
    private val e12 = ep(1, 2)
    private val e13 = ep(1, 3)
    private val e21 = ep(2, 1)
    private val e22 = ep(2, 2)
    private val id: (PlaylistItem) -> String = { TitresMedia.getUniversalId(it) }

    private fun vues(titres: List<PlaylistItem>, existante: (PlaylistItem) -> PlaybackProgress? = { null }, titreSerie: String? = null) =
        MarquageVu.progressionsVues(titres, "default", id, existante, titreSerie, maintenant = 1_000L)

    // --- Ce que le menu propose ---

    @Test fun unFilmSeMarqueSeul() = assertEquals(MarquageVu.Portee.TITRE, MarquageVu.portee(
        PlaylistItem(title = "Inception (2010)", url = "http://x/movie/u/p/1.mkv", id = "xtream_vod_3_1", isMovie = true)))

    @Test fun unEpisodeSeMarqueSeul() = assertEquals(MarquageVu.Portee.TITRE, MarquageVu.portee(e12))

    @Test fun unDossierDeSerieMarqueLaSerie() = assertEquals(MarquageVu.Portee.SERIE, MarquageVu.portee(
        PlaylistItem(title = "Vigil", url = "folder://38", id = "folder_series_info_3_38")))

    @Test fun unDossierDeSaisonMarqueLaSaison() {
        val saison = PlaylistItem(title = "Saison 2", url = "folder://38_2", id = "folder_series_season_3_38_2", seriesTitle = "Vigil", seasonNumber = "2")
        assertEquals(MarquageVu.Portee.SAISON, MarquageVu.portee(saison))
        assertEquals(2, MarquageVu.numeroSaison(saison))
    }

    @Test fun rienPourUneChaineUneRadioUneCategorieOuTheMovieDB() {
        assertEquals(MarquageVu.Portee.AUCUNE, MarquageVu.portee(PlaylistItem(title = "TF1 HD", url = "http://x/live/u/p/1.ts", id = "xtream_live_3_1")))
        assertEquals(MarquageVu.Portee.AUCUNE, MarquageVu.portee(PlaylistItem(title = "Classic 21", url = "http://radio/1", id = "radio_1", isRadio = true)))
        assertEquals(MarquageVu.Portee.AUCUNE, MarquageVu.portee(PlaylistItem(title = "Films FR", url = "folder://cat_5", id = "folder_vod_cat_3_5", group = "FILMS")))
        assertEquals(MarquageVu.Portee.AUCUNE, MarquageVu.portee(PlaylistItem(title = "Vigil", url = "tmdb://tv/123", id = "tmdb_show_123", tmdbId = "123")))
    }

    @Test fun etatsDuMenu() {
        val rien = MarquageVu.etat(listOf(e11, e12)) { null }
        assertTrue(rien.proposerVu); assertFalse(rien.proposerNonVu)
        val fini = PlaybackProgress(mediaId = "m", positionMs = 95_000, durationMs = 100_000)
        val tout = MarquageVu.etat(listOf(e11, e12)) { fini }
        assertFalse(tout.proposerVu); assertTrue(tout.proposerNonVu)
        val enCours = PlaybackProgress(mediaId = "m", positionMs = 30_000, durationMs = 100_000)
        val melange = MarquageVu.etat(listOf(e11, e12)) { if (it == e11) fini else enCours }
        assertTrue(melange.proposerVu); assertTrue(melange.proposerNonVu)
        val vide = MarquageVu.etat(emptyList()) { null }
        assertFalse(vide.proposerVu); assertFalse(vide.proposerNonVu)
    }

    // --- Les progressions « vu » ---

    @Test
    fun vuArriveAuBoutSousLIdentifiantDeLaLecture() {
        val p = vues(listOf(e12)).single()
        assertEquals(TitresMedia.getUniversalId(e12), p.mediaId)
        assertEquals("default", p.profileId)
        assertEquals(p.durationMs, p.positionMs)
        assertEquals(WatchStatus.FINISHED, getWatchStatus(p))
        assertTrue(ProchainEpisode.estVu(p))
    }

    @Test
    fun laDureeDejaConnueEstReprise() {
        val avant = PlaybackProgress(mediaId = "m", positionMs = 600_000, durationMs = 2_700_000, tmdbId = "77")
        val p = vues(listOf(e12), existante = { avant }).single()
        assertEquals(2_700_000L, p.positionMs)
        assertEquals(2_700_000L, p.durationMs)
        assertEquals("77", p.tmdbId)
    }

    @Test
    fun unTitreJamaisLanceNeSeReprendPasEnCours() {
        val p = vues(listOf(e11)).single()
        assertEquals(MarquageVu.DUREE_INCONNUE_MS, p.durationMs)
        // La reprise demande plus de 30 s jouées et plus de 30 s restantes (PlayerViewModel) : jamais ici
        assertFalse(p.positionMs > 30_000 && (p.durationMs - p.positionMs) > 30_000)
        assertEquals(0L, PositionDepart.avecProgressionTele(0L, p.positionMs, p.durationMs))
    }

    @Test
    fun lesEpisodesSontRangesDansLOrdreEtLeDernierEstLePlusRecent() {
        val p = vues(listOf(e13, e11, e12))
        assertEquals(listOf(e11, e12, e13).map(id), p.map { it.mediaId })
        assertTrue(p[0].lastUpdated < p[1].lastUpdated && p[1].lastUpdated < p[2].lastUpdated)
    }

    @Test
    fun apresUneSaisonMarqueeLeProchainEpisodeEstLaSaisonSuivante() {
        val p = vues(listOf(e11, e12, e13)).associateBy { it.mediaId }
        val suivant = ProchainEpisode.choisir(listOf(e11, e12, e13, e21, e22)) { p[id(it)] }
        assertEquals(e21, suivant)
    }

    @Test
    fun leRepereDeLaSaisonPasseAuVert() {
        val p = vues(listOf(e11, e12, e13))
        assertEquals(WatchStatus.FINISHED, getSeriesWatchStatus(p, "1"))
        assertEquals(WatchStatus.NONE, getSeriesWatchStatus(p, "2"))
    }

    @Test
    fun unDoublonNEstEcritQuUneFois() = assertEquals(1, vues(listOf(e12, e12.copy(url = "http://autre/12.mkv"))).size)

    @Test
    fun leNomDeSerieManquantEstComplete() {
        val sansNom = ep(1, 2, serie = null)
        assertEquals("Vigil", vues(listOf(sansNom), titreSerie = "Vigil").single().seriesTitle)
        assertEquals("Vigil", vues(listOf(e12), titreSerie = "Autre").single().seriesTitle)
    }

    // --- Non vu, saisons, messages ---

    @Test
    fun nonVuEffaceLIdentifiantUniverselEtLIdentifiantBrut() =
        assertEquals(listOf(id(e12), e12.id), MarquageVu.identifiantsAEffacer(listOf(e12), id))

    @Test
    fun episodesDUneSaison() = assertEquals(listOf(e21, e22), MarquageVu.episodesDeLaSaison(listOf(e11, e21, e12, e22), 2))

    @Test
    fun messages() {
        assertEquals("« Vigil S01E02 » marqué comme vu ✅", MarquageVu.message(1, true, "Vigil S01E02"))
        assertEquals("Saison 2 : 6 épisodes marqués comme vus ✅", MarquageVu.message(6, true, "Saison 2"))
        assertEquals("Saison 2 : 6 épisodes marqués comme non vus ✅", MarquageVu.message(6, false, "Saison 2"))
        assertEquals("Aucun épisode trouvé", MarquageVu.message(0, true, "Vigil"))
    }
}
