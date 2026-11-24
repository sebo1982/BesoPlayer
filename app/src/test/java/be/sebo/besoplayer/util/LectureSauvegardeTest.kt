package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.BackupData
import be.sebo.besoplayer.data.model.DnsBackup
import be.sebo.besoplayer.data.model.EpgSource
import be.sebo.besoplayer.data.model.M3UAccount
import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.RadioItem
import be.sebo.besoplayer.data.model.ReglagesBackup
import be.sebo.besoplayer.data.model.TmdbBackup
import be.sebo.besoplayer.data.model.TraktBackup
import be.sebo.besoplayer.data.model.UserProfile
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Import d'une sauvegarde faite par une ancienne version (24/11/2026) : la progression d'avant les profils
 * n'a pas de profileId, Gson le laissait vide et la base refusait l'enregistrement
 * (« getClass() on a null object reference »).
 */
class LectureSauvegardeTest {

    private val gson = Gson()

    // Forme réelle d'une sauvegarde d'octobre 2026 : rubriques relevées sur un fichier du 18/10, valeurs inventées.
    private val ancienne = """
        {"version":1,
         "playbackProgress":[{"mediaId":"vod_123","positionMs":600000,"durationMs":5400000,"lastUpdated":1760800000000,"seriesTitle":"Une série"}],
         "radios":[{"id":4,"name":"Radio Test","url":"http://radio.test/flux","group":"Belgique"}],
         "favorites":[{"title":"Film","url":"http://exemple.test/film.mkv","id":"fav_1","isLocked":false}],
         "dnsSettings":{"selectedProvider":"Cloudflare","customProviders":[],"hiddenProviders":[]}}
    """.trimIndent()

    @Test
    fun gsonSeul_laisseLeProfilVide_causeDeLErreur() {
        val p = gson.fromJson(ancienne, BackupData::class.java).playbackProgress!!.first()
        val profil: String? = p.profileId
        assertNull(profil)
    }

    @Test
    fun progressionSansProfil_vaAuProfilPrincipal() {
        val lecture = LectureSauvegarde.lire(ancienne, gson)!!
        val p = lecture.sauvegarde.playbackProgress!!.single()
        assertEquals("default", p.profileId)
        assertEquals(UserProfile.DEFAULT_USER.id, p.profileId)
        assertEquals("vod_123", p.mediaId)
        assertEquals(600000L, p.positionMs)
        assertEquals(5400000L, p.durationMs)
        assertEquals(1760800000000L, p.lastUpdated)
        assertEquals("Une série", p.seriesTitle)
        assertEquals(0, lecture.elementsEcartes)
        // Le reste de l'ancienne sauvegarde passe tel quel.
        assertEquals("Belgique", lecture.sauvegarde.radios!!.single().group)
        assertEquals("fav_1", lecture.sauvegarde.favorites!!.single().id)
        assertEquals("Cloudflare", lecture.sauvegarde.dnsSettings!!.selectedProvider)
    }

    @Test
    fun profilPresent_garde_profilBlancOuNul_principal() {
        val json = """{"playbackProgress":[
            {"profileId":"a1b2","mediaId":"m1","positionMs":1,"durationMs":2},
            {"profileId":"  ","mediaId":"m2","positionMs":1,"durationMs":2},
            {"profileId":null,"mediaId":"m3","positionMs":1,"durationMs":2}]}"""
        val liste = LectureSauvegarde.lire(json, gson)!!.sauvegarde.playbackProgress!!
        assertEquals(listOf("a1b2", "default", "default"), liste.map { it.profileId })
    }

    @Test
    fun champsEvidents_completes() {
        val json = """{"radios":[{"name":"R","url":"http://r"}],
            "favorites":[{"title":"F","url":"http://f"}],
            "history":[{"title":"H","url":"http://h","id":null}],
            "profiles":[{"id":"p","name":"N"}]}"""
        val s = LectureSauvegarde.lire(json, gson)!!.sauvegarde
        assertEquals("Mes Radios", s.radios!!.single().group)
        assertEquals("http://f", s.favorites!!.single().id)
        assertEquals("http://h", s.history!!.single().id)
        assertEquals("Person", s.profiles!!.single().iconName)
        assertEquals("#3F51B5", s.profiles!!.single().avatarColorHex)
    }

    @Test
    fun elementsIncomplets_ecartesEtComptes() {
        val json = """{"accounts":[{"name":"Sans adresse"},{"name":"Bon","url":"http://ok"},null],
            "playbackProgress":[{"positionMs":5,"durationMs":9},{"mediaId":"m","positionMs":5,"durationMs":9}],
            "epgSources":[{"url":"http://epg"}],
            "profiles":[{"id":"p1"},{"id":"p2","name":"Invité"}]}"""
        val lecture = LectureSauvegarde.lire(json, gson)!!
        assertEquals(listOf("Bon"), lecture.sauvegarde.accounts!!.map { it.name })
        assertEquals(listOf("m"), lecture.sauvegarde.playbackProgress!!.map { it.mediaId })
        assertTrue(lecture.sauvegarde.epgSources!!.isEmpty())
        assertEquals(listOf("p2"), lecture.sauvegarde.profiles!!.map { it.id })
        assertEquals(5, lecture.elementsEcartes)
    }

    @Test
    fun dns_sansFournisseurIgnore_listesManquantesVides() {
        assertNull(LectureSauvegarde.lire("""{"dnsSettings":{"customProviders":["x"]}}""", gson)!!.sauvegarde.dnsSettings)
        val dns = LectureSauvegarde.lire("""{"dnsSettings":{"selectedProvider":"Google"}}""", gson)!!.sauvegarde.dnsSettings!!
        assertEquals("Google", dns.selectedProvider)
        assertTrue(dns.customProviders.isEmpty())
        assertTrue(dns.hiddenProviders.isEmpty())
    }

    @Test
    fun rubriqueMalFormee_ecartee() {
        val s = LectureSauvegarde.lire("""{"radios":{"name":"x"},"traktAuth":"texte","accounts":[{"name":"A","url":"http://a"}]}""", gson)!!.sauvegarde
        assertNull(s.radios)
        assertNull(s.traktAuth)
        assertEquals(1, s.accounts!!.size)
    }

    @Test
    fun pasUneSauvegarde_rendNull() {
        assertNull(LectureSauvegarde.lire("", gson))
        assertNull(LectureSauvegarde.lire("[1,2]", gson))
        assertNull(LectureSauvegarde.lire("\"texte\"", gson))
    }

    @Test
    fun sauvegardeRecente_inchangee() {
        val origine = BackupData(
            accounts = listOf(M3UAccount(id = 3, name = "Compte", url = "http://c", username = "u", password = "p", createdAt = 1L)),
            epgSources = listOf(EpgSource(id = 1, name = "EPG", url = "http://e", lastUpdated = 2L)),
            favorites = listOf(PlaylistItem(title = "F", url = "http://f", id = "fav")),
            dnsSettings = DnsBackup("Google", setOf("1.1.1.1"), emptySet()),
            traktAuth = TraktBackup("a", "r"),
            tmdbSettings = TmdbBackup(null),
            radios = listOf(RadioItem(id = 4, name = "R", url = "http://r", group = "Belgique")),
            playbackProgress = listOf(PlaybackProgress(profileId = "a1b2", mediaId = "m", positionMs = 1, durationMs = 2, lastUpdated = 3)),
            history = listOf(PlaylistItem(title = "H", url = "http://h")),
            profiles = listOf(UserProfile(id = "a1b2", name = "Enfants")),
            reglages = ReglagesBackup(autoPlayNext = true)
        )
        val lecture = LectureSauvegarde.lire(gson.toJson(origine), gson)!!
        assertEquals(origine, lecture.sauvegarde)
        assertEquals(0, lecture.elementsEcartes)
    }
}
