package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Émission en cours dans la barre de lecture et la notification (01/12/2026) : seulement pour une chaîne en direct,
 * jamais pour un replay qui garde l'identifiant de sa chaîne ; relecture du guide à la fin de l'émission.
 */
class ProgrammeEnCoursTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun instant(heure: Int, minute: Int): Long = Calendar.getInstance(utc).apply {
        clear()
        set(2026, Calendar.DECEMBER, 1, heure, minute, 0)
    }.timeInMillis

    private val chaine = PlaylistItem(title = "BE - La Une HD", url = "http://h:11254/live/u/p/101.ts", id = "xt_live_101", group = "Belgique")
    private val emission = EpgProgram(channelId = "laune.be", title = "Star Academy", startTime = instant(20, 0), endTime = instant(21, 30))

    @Test
    fun chaineEnDirectConcernee() {
        assertTrue(ProgrammeEnCours.concerne(chaine))
        val stalker = PlaylistItem(title = "TF1", url = "stalker://http://p/c/|00:1A:79:00:00:00|ffmpeg http://localhost/ch/1|1", id = "stalker_live_1")
        assertTrue(ProgrammeEnCours.concerne(stalker))
    }

    @Test
    fun filmsEpisodesEtReplaysNonConcernes() {
        assertFalse(ProgrammeEnCours.concerne(null))
        assertFalse(ProgrammeEnCours.concerne(PlaylistItem(title = "Matrix 1999", url = "http://h/movie/u/p/2.mkv", id = "xt_vod_2")))
        assertFalse(ProgrammeEnCours.concerne(PlaylistItem(title = "Breaking Bad S01E02", url = "http://h/series/u/p/3.mkv", id = "xt_ep_3")))
        // Même identifiant que la chaîne (PlayerViewModel.playChannel) : sans la règle, il afficherait le direct
        val replay = chaine.copy(url = "http://h:11254/timeshift/u/p/60/2026-11-20:12-00/101.ts", title = "[Replay] BE - La Une HD - Le JT")
        assertFalse(ProgrammeEnCours.concerne(replay))
    }

    @Test
    fun radiosDossiersEtFichiersNonConcernes() {
        assertFalse(ProgrammeEnCours.concerne(PlaylistItem(title = "Classic 21", url = "http://r/stream.mp3", id = "radio_7", isRadio = true)))
        assertFalse(ProgrammeEnCours.concerne(PlaylistItem(title = "Sport", url = "folder://sport", id = "dossier_sport", isFolder = true)))
        assertFalse(ProgrammeEnCours.concerne(PlaylistItem(title = "Film gardé", url = "file:///sdcard/film.mp4", id = "download_12")))
        assertFalse(ProgrammeEnCours.concerne(PlaylistItem(title = "Vidéo", url = "content://media/external/video/5", id = "local_5")))
    }

    @Test
    fun avancementDeLEmission() {
        assertEquals(0f, ProgrammeEnCours.avancement(emission, instant(19, 50)), 0.0001f)
        assertEquals(0.5f, ProgrammeEnCours.avancement(emission, instant(20, 45)), 0.0001f)
        assertEquals(1f, ProgrammeEnCours.avancement(emission, instant(22, 0)), 0.0001f)
        // Guide sans durée : pas de division par zéro
        assertEquals(0f, ProgrammeEnCours.avancement(emission.copy(endTime = emission.startTime), instant(20, 10)), 0.0001f)
    }

    @Test
    fun relectureALaFinDeLEmission() {
        // Fin à 21h30, il est 21h20 : relecture 10 min et 1 s plus tard
        assertEquals(10 * 60_000L + 1_000L, ProgrammeEnCours.delaiAvantRelecture(emission, instant(21, 20)))
        // Sans émission : nouvel essai dans 5 min
        assertEquals(ProgrammeEnCours.SANS_EMISSION_MS, ProgrammeEnCours.delaiAvantRelecture(null, instant(21, 20)))
    }

    @Test
    fun relectureBornee() {
        // Émission qui se termine dans 3 h : relecture quand même dans 30 min (guide remis à jour entre-temps)
        val longue = emission.copy(endTime = instant(23, 59))
        assertEquals(ProgrammeEnCours.DELAI_MAXIMUM_MS, ProgrammeEnCours.delaiAvantRelecture(longue, instant(20, 0)))
        // Fin déjà passée selon le guide : pas de relecture en boucle
        assertEquals(ProgrammeEnCours.DELAI_MINIMUM_MS, ProgrammeEnCours.delaiAvantRelecture(emission, instant(21, 45)))
    }

    @Test
    fun ligneDeLaNotification() {
        assertEquals("20h00", ProgrammeEnCours.heure(emission.startTime, utc))
        assertEquals("Star Academy · 20h00 - 21h30", ProgrammeEnCours.ligneNotification(emission.copy(title = " Star Academy "), utc))
    }

    @Test
    fun notificationDuTelephoneMontreLEmission() {
        assertEquals("Star Academy · 20h00 - 21h30", ProgrammeEnCours.artisteNotification(chaine, emission, estTele = false, zone = utc))
    }

    @Test
    fun sinonLaCategorieCommeAvant() {
        // Télé, émission inconnue ou vide, replay ou film : la catégorie, comme avant
        assertEquals("Belgique", ProgrammeEnCours.artisteNotification(chaine, emission, estTele = true, zone = utc))
        assertEquals("Belgique", ProgrammeEnCours.artisteNotification(chaine, null, estTele = false, zone = utc))
        assertEquals("Belgique", ProgrammeEnCours.artisteNotification(chaine, emission.copy(title = "  "), estTele = false, zone = utc))
        val replay = chaine.copy(url = "http://h:11254/timeshift/u/p/60/2026-11-20:12-00/101.ts", title = "[Replay] BE - La Une HD - Le JT")
        assertEquals("Belgique", ProgrammeEnCours.artisteNotification(replay, emission, estTele = false, zone = utc))
        assertEquals("", ProgrammeEnCours.artisteNotification(PlaylistItem(title = "Matrix 1999", url = "http://h/movie/u/p/2.mkv"), emission, estTele = false, zone = utc))
    }
}
