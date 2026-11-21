package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Une chaîne en direct démarre au direct : une position la ferait rouvrir deux fois chez le fournisseur
 * (mesure du 20/11/2026). Films, épisodes et replays gardent leur position.
 */
class PositionDepartTest {

    private val position = 252_000L // 4 min 12, comme une chaîne regardée depuis quatre minutes

    @Test
    fun chaineXtreamEnDirectDemarreAuDirect() {
        val item = PlaylistItem(title = "BE - La Une HD", url = "http://h:11254/live/u/p/101.ts", id = "xt_live_101")
        assertFalse(PositionDepart.garderPosition(item))
        assertEquals(0L, PositionDepart.depart(item, position))
    }

    @Test
    fun chaineStalkerEnDirectDemarreAuDirect() {
        val item = PlaylistItem(title = "TF1", url = "stalker://http://p/c/|00:1A:79:00:00:00|ffmpeg http://localhost/ch/1|1", id = "stalker_live_1")
        assertEquals(0L, PositionDepart.depart(item, position))
    }

    @Test
    fun radioDemarreAuDirect() {
        val item = PlaylistItem(title = "Classic 21", url = "http://r/stream.mp3", id = "radio_7", isRadio = true)
        assertEquals(0L, PositionDepart.depart(item, position))
    }

    @Test
    fun filmGardeSaPosition() {
        val item = PlaylistItem(title = "Matrix 1999", url = "http://h/movie/u/p/2.mkv", id = "xt_vod_2")
        assertEquals(position, PositionDepart.depart(item, position))
    }

    @Test
    fun episodeGardeSaPosition() {
        val xtream = PlaylistItem(title = "Breaking Bad S01E02", url = "http://h/series/u/p/3.mkv", id = "xt_ep_3")
        val stalker = PlaylistItem(title = "Episode 2", url = "stalker://b|m|c|9", id = "stalker_series_9_2", seriesTitle = "Dark")
        assertEquals(position, PositionDepart.depart(xtream, position))
        assertEquals(position, PositionDepart.depart(stalker, position))
    }

    @Test
    fun replayDuGuideGardeSaPosition() {
        // Même identifiant que la chaîne, seuls l'adresse et le titre changent (PlayerViewModel.playChannel)
        val chaine = PlaylistItem(title = "BE - La Une HD", url = "http://h:11254/live/u/p/101.ts", id = "xt_live_101")
        val replay = chaine.copy(url = "http://h:11254/timeshift/u/p/60/2026-11-20:12-00/101.ts", title = "[Replay] BE - La Une HD - Le JT")
        assertTrue(PositionDepart.estReplay(replay))
        assertEquals(position, PositionDepart.depart(replay, position))
    }

    @Test
    fun adressesDeRattrapageReconnues() {
        val base = PlaylistItem(title = "Chaîne", url = "", id = "m3u_1_x")
        assertTrue(PositionDepart.estReplay(base.copy(url = "stalker://b|m|c|1|archive|1763640000|3600")))
        assertTrue(PositionDepart.estReplay(base.copy(url = "http://f/ch/timeshift_abs-1763640000.ts")))
        assertTrue(PositionDepart.estReplay(base.copy(url = "http://f/ch/index-timeshift_rel-600.m3u8")))
        assertTrue(PositionDepart.estReplay(base.copy(url = "http://f/ch.m3u8?utc=1763640000&lutc=1763643600")))
        assertFalse(PositionDepart.estReplay(base.copy(url = "http://h:11254/live/u/p/101.ts")))
    }

    @Test
    fun positionNulleResteNulle() {
        val film = PlaylistItem(title = "Matrix 1999", url = "http://h/movie/u/p/2.mkv", id = "xt_vod_2")
        assertEquals(0L, PositionDepart.depart(film, 0L))
        assertEquals(0L, PositionDepart.depart(film, -1L))
    }

    // 21/11/2026 : épisode lancé sur le téléphone puis envoyé, la télé l'avait laissé vers 37 min.
    private val duree = 2_700_000L      // 45 min
    private val tele37 = 2_220_000L     // 37 min

    @Test
    fun telephoneAuDebutLaTeleReprendSaPosition() {
        assertEquals(tele37, PositionDepart.avecProgressionTele(0L, tele37, duree))
        assertEquals(tele37, PositionDepart.avecProgressionTele(8_000L, tele37, duree))
        assertEquals(tele37, PositionDepart.avecProgressionTele(119_000L, tele37, duree))
    }

    @Test
    fun telephoneVraimentLanceGardeSaPosition() {
        // Au-delà de deux minutes, la position du téléphone est voulue, même en arrière de la télé.
        assertEquals(120_000L, PositionDepart.avecProgressionTele(120_000L, tele37, duree))
        assertEquals(1_200_000L, PositionDepart.avecProgressionTele(1_200_000L, tele37, duree))
    }

    @Test
    fun televisionPasAssezLoinGardeLaPositionDuTelephone() {
        assertEquals(0L, PositionDepart.avecProgressionTele(0L, 25_000L, duree))
        assertEquals(60_000L, PositionDepart.avecProgressionTele(60_000L, 80_000L, duree))
        // 30 s pile : comme la reprise proposée par la télé (plus de 30 s), on ne reprend pas.
        assertEquals(0L, PositionDepart.avecProgressionTele(0L, 30_000L, duree))
        assertEquals(30_001L, PositionDepart.avecProgressionTele(0L, 30_001L, duree))
    }

    @Test
    fun videoFinieSurLaTeleRepartDuDebut() {
        // Vu à 90 % : comme les listes et le prochain épisode, la vidéo compte comme finie.
        assertEquals(0L, PositionDepart.avecProgressionTele(0L, 2_430_000L, duree))
        assertEquals(2_429_000L, PositionDepart.avecProgressionTele(0L, 2_429_000L, duree))
    }

    @Test
    fun sansProgressionDeLaTeleRienNeChange() {
        assertEquals(5_000L, PositionDepart.avecProgressionTele(5_000L, null, null))
        assertEquals(5_000L, PositionDepart.avecProgressionTele(5_000L, tele37, 0L))
        assertEquals(5_000L, PositionDepart.avecProgressionTele(5_000L, tele37, null))
    }

    @Test
    fun progressionChercheeSeulementPourFilmsEtEpisodes() {
        val film = PlaylistItem(title = "Matrix 1999", url = "http://h/movie/u/p/2.mkv", id = "xt_vod_2")
        val episode = PlaylistItem(title = "Breaking Bad S01E02", url = "http://h/series/u/p/3.mkv", id = "xt_ep_3")
        val chaine = PlaylistItem(title = "BE - La Une HD", url = "http://h:11254/live/u/p/101.ts", id = "xt_live_101")
        val replay = chaine.copy(url = "http://h:11254/timeshift/u/p/60/2026-11-20:12-00/101.ts", title = "[Replay] BE - La Une HD - Le JT")
        assertTrue(PositionDepart.chercherProgressionTele(film))
        assertTrue(PositionDepart.chercherProgressionTele(episode))
        assertFalse(PositionDepart.chercherProgressionTele(chaine))
        assertFalse(PositionDepart.chercherProgressionTele(replay))
    }

    @Test
    fun libellesDePosition() {
        assertEquals("37:00", PositionDepart.libelle(tele37))
        assertEquals("0:08", PositionDepart.libelle(8_000L))
        assertEquals("1:05:09", PositionDepart.libelle(3_909_000L))
        assertEquals("0:00", PositionDepart.libelle(-5L))
    }
}
