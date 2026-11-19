package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plantage du 19/11/2026 (WSA, liste des séries d'un compte Enigma2) :
 * « Key "folder_series_info_15_enigma2" was already used ».
 */
class IdentifiantsTest {

    private fun element(id: String, titre: String = id) = PlaylistItem(title = titre, url = "folder://$id", id = id)

    @Test
    fun serieEnigmaLueDansSeriesIdEtPasDansLeNomDuProgramme() {
        val adresse = "http://serveur:8080/enigma2.php?username=u&password=p&type=get_seasons&series_id=1234"
        assertEquals("1234", Identifiants.depuisAdresse(adresse, Identifiants.CLES_SERIE))
        assertEquals("1234", Identifiants.depuisAdresse(adresse))
    }

    @Test
    fun deuxSeriesDuMemeServeurOntDeuxNumerosDifferents() {
        val a = Identifiants.depuisAdresse("http://s/enigma2.php?type=get_seasons&series_id=12", Identifiants.CLES_SERIE)
        val b = Identifiants.depuisAdresse("http://s/enigma2.php?type=get_seasons&series_id=13", Identifiants.CLES_SERIE)
        assertNotEquals(a, b)
    }

    @Test
    fun nomDeProgrammeSansNumeroDonneUneReponseVide() {
        assertEquals("", Identifiants.depuisAdresse("http://s/enigma2.php?username=u&password=p&type=get_seasons"))
        assertEquals("", Identifiants.depuisAdresse("http://s/player_api.php"))
        assertEquals("", Identifiants.depuisAdresse("http://serveur"))
        assertEquals("", Identifiants.depuisAdresse("   "))
    }

    @Test
    fun anciennesAdressesDonnentLeMemeNumeroQuAvant() {
        // Ces formes marchaient déjà : le numéro ne doit pas changer (favoris et progression)
        assertEquals("553596", Identifiants.depuisAdresse("http://s:80/live/u/p/553596.ts"))
        assertEquals("777", Identifiants.depuisAdresse("http://s/movie/u/p/777.mkv"))
        assertEquals("42", Identifiants.depuisAdresse("http://s/play?stream_id=42&x=1"))
        assertEquals("553596", Identifiants.depuisAdresse("http://s/live/u/p/553596.ts?token=abc"))
        assertEquals("abc", Identifiants.depuisAdresse("http://s/live/u/p/abc"))
    }

    @Test
    fun ordreDesParametresRespecte() {
        val adresse = "http://s/enigma2.php?stream_id=5&series_id=9"
        assertEquals("9", Identifiants.depuisAdresse(adresse, Identifiants.CLES_SERIE))
        assertEquals("5", Identifiants.depuisAdresse(adresse, Identifiants.CLES_FLUX))
    }

    @Test
    fun identifiantDeSecoursStableEtDistinct() {
        val a = Identifiants.deSecours("http://s/enigma2.php?type=get_seasons&x=1")
        assertEquals(a, Identifiants.deSecours("http://s/enigma2.php?type=get_seasons&x=1"))
        assertNotEquals(a, Identifiants.deSecours("http://s/enigma2.php?type=get_seasons&x=2"))
        assertTrue(a.startsWith("h"))
    }

    @Test
    fun doublonsRetiresPremierGardeOrdreConserve() {
        val liste = listOf(
            element("folder_series_info_15_enigma2", "Série A"),
            element("folder_series_info_15_7"),
            element("folder_series_info_15_enigma2", "Série B")
        )
        val propre = Identifiants.sansDoublons(liste)
        assertEquals(listOf("folder_series_info_15_enigma2", "folder_series_info_15_7"), propre.map { it.id })
        assertEquals("Série A", propre.first().title)
    }

    @Test
    fun listeSansDoublonRendueTelleQuelle() {
        val liste = listOf(element("a"), element("b"), element("c"))
        assertSame(liste, Identifiants.sansDoublons(liste))
        val vide = emptyList<PlaylistItem>()
        assertSame(vide, Identifiants.sansDoublons(vide))
    }

    @Test
    fun doublonsNotesDansLeJournalQuandOnLeDemande() {
        CrashJournal.viderNotes()
        Identifiants.sansDoublons(listOf(element("x"), element("x"), element("x")), "Essai doublons")
        val notes = CrashJournal.notesRecentes()
        assertTrue(notes.any { it.contains("Essai doublons") && it.contains("2 élément(s) en double") })
    }
}
