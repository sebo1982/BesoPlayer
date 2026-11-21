package com.example.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException

/** Mémoire du renvoi pendant la lecture d'un film ou d'un épisode (mesure du 21/11/2026). */
class MemoireRenvoisTest {

    private val origine = "http://portail.exemple:80/series/u/p/123.mkv"
    private val finale = "http://fichiers.exemple:8080/jeton/123.mkv"

    /** Faux lecteur : le portail renvoie vers le serveur du fichier, qui peut refuser. */
    private inner class FauxServeur(var fichierRefuse: Boolean = false, var interrompu: Boolean = false) {
        val demandes = mutableListOf<String>()
        var derniere: String? = null
        var fermetures = 0

        fun ouvrir(m: MemoireRenvois): Long = m.ouvrir(origine, { adresse ->
            demandes.add(adresse)
            if (interrompu) throw IOException("annulé", InterruptedIOException())
            if (adresse == finale && fichierRefuse) throw IOException("HTTP 403")
            derniere = if (adresse == origine) finale else adresse
            1_000L
        }, { derniere }, { fermetures++ })
    }

    @Test
    fun premiereOuverturePasseParLePortailEtRetientLeFichier() {
        val m = MemoireRenvois()
        val s = FauxServeur()
        s.ouvrir(m)
        assertEquals(listOf(origine), s.demandes)
        assertEquals(finale, m.connue(origine))
    }

    @Test
    fun sautsSuivantsVontDirectementAuFichier() {
        val m = MemoireRenvois()
        val s = FauxServeur()
        repeat(4) { s.ouvrir(m) }
        // Démarrage par le portail, puis index, reprise et saut directement au serveur du fichier
        assertEquals(listOf(origine, finale, finale, finale), s.demandes)
    }

    @Test
    fun fichierQuiRefuseRepasseParLePortailSansErreur() {
        val m = MemoireRenvois()
        val s = FauxServeur()
        s.ouvrir(m)
        s.fichierRefuse = true
        assertEquals(1_000L, s.ouvrir(m))
        assertEquals(listOf(origine, finale, origine), s.demandes)
        assertEquals(1, s.fermetures)
    }

    @Test
    fun apresUnRefusPlusDEssaiPourCetteLecture() {
        val m = MemoireRenvois()
        val s = FauxServeur()
        s.ouvrir(m)
        s.fichierRefuse = true
        s.ouvrir(m)
        s.ouvrir(m)
        // Pas un essai raté à chaque saut : une seule tentative refusée, puis le chemin d'avant
        assertEquals(listOf(origine, finale, origine, origine), s.demandes)
        assertNull(m.connue(origine))
    }

    @Test
    fun sansRenvoiRienNEstRetenu() {
        val m = MemoireRenvois()
        m.ouvrir(origine, { 1L }, { origine }, {})
        assertNull(m.connue(origine))
    }

    @Test
    fun ouvertureInterrompueTransmiseSansRienOublier() {
        val m = MemoireRenvois()
        val s = FauxServeur()
        s.ouvrir(m)
        s.interrompu = true
        try {
            s.ouvrir(m)
            fail("l'interruption doit être transmise")
        } catch (e: IOException) {
            // attendu
        }
        assertEquals(finale, m.connue(origine))
        assertEquals(0, s.fermetures)
    }

    @Test(expected = IOException::class)
    fun echecDuPortailTransmis() {
        val m = MemoireRenvois()
        m.ouvrir(origine, { throw IOException("portail injoignable") }, { null }, {})
    }

    @Test
    fun capaciteBornee() {
        val m = MemoireRenvois(capacite = 2)
        for (i in 1..5) m.ouvrir("http://p/$i", { 1L }, { "http://f/$i" }, {})
        assertNull(m.connue("http://p/1"))
        assertEquals("http://f/5", m.connue("http://p/5"))
    }
}
