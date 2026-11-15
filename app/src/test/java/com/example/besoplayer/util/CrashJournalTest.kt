package com.example.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le carnet de plantages ne doit garder aucun identifiant de fournisseur. */
class CrashJournalTest {

    @Test
    fun masqueLesParametresDeConnexion() {
        assertEquals(
            "http://h.tv:8080/player_api.php?username=***&password=***&action=get_live_streams",
            CrashJournal.masquer("http://h.tv:8080/player_api.php?username=jean&password=s3cret!&action=get_live_streams")
        )
    }

    @Test
    fun masqueLeCheminDesFluxXtream() {
        assertEquals(
            "http://h.tv:8080/live/***/***/12345.ts",
            CrashJournal.masquer("http://h.tv:8080/live/jean/s3cret/12345.ts")
        )
        assertEquals(
            "http://h.tv/movie/***/***/99.mkv",
            CrashJournal.masquer("http://h.tv/movie/jean/s3cret/99.mkv")
        )
    }

    @Test
    fun masqueLesAdressesMac() {
        assertEquals("mac=***", CrashJournal.masquer("mac=00:1A:79:AB:CD:EF"))
        assertEquals("Cookie: **:**:**:**:**:**; stb", CrashJournal.masquer("Cookie: 00:1A:79:ab:cd:ef; stb"))
        assertEquals("id **:**:**:**:**:**", CrashJournal.masquer("id 00-1A-79-AB-CD-EF"))
    }

    @Test
    fun noteMasqueLesIdentifiantsEtNeSeRepetePas() {
        CrashJournal.viderNotes()
        val e = java.io.IOException("échec http://h.tv/get.php?username=jean&password=s3cret")
        CrashJournal.note("Liste M3U", e)
        CrashJournal.note("Liste M3U", e)
        val notes = CrashJournal.notesRecentes()
        assertEquals(1, notes.size)
        assertTrue(notes[0], notes[0].contains("Liste M3U"))
        assertFalse(notes[0], notes[0].contains("s3cret"))
        assertFalse(notes[0], notes[0].contains("jean"))
    }

    @Test
    fun noteIgnoreLesAnnulationsEtGardeLesQuaranteDernieres() {
        CrashJournal.viderNotes()
        CrashJournal.note("Écran quitté", kotlinx.coroutines.CancellationException("parti"))
        assertTrue(CrashJournal.notesRecentes().isEmpty())
        repeat(50) { CrashJournal.note("Endroit $it", IllegalStateException("x")) }
        val notes = CrashJournal.notesRecentes()
        assertEquals(40, notes.size)
        assertTrue(notes.last(), notes.last().contains("Endroit 49"))
    }

    @Test
    fun laisseLeResteIntact() {
        val pile = "java.lang.IllegalStateException: boom à 23:58:12\n\tat com.example.besoplayer.X.y(X.kt:12)"
        assertEquals(pile, CrashJournal.masquer(pile))
    }
}
