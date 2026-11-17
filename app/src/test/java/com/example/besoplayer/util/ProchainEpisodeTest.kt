package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaybackProgress
import com.example.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProchainEpisodeTest {
    private fun ep(s: Int, e: Int) = PlaylistItem(title = "Serie S0${s}E0$e", seasonNumber = "$s", id = "ep_${s}_$e", url = "http://x/$s/$e")
    private fun pr(pos: Long, quand: Long, duree: Long = 100_000L) =
        PlaybackProgress(mediaId = "m", positionMs = pos, durationMs = duree, lastUpdated = quand)

    private val e11 = ep(1, 1)
    private val e12 = ep(1, 2)
    private val e13 = ep(1, 3)
    private val e21 = ep(2, 1)
    private val e22 = ep(2, 2)
    private val liste = listOf(e11, e12, e13, e21, e22)

    private fun choisir(vararg p: Pair<PlaylistItem, PlaybackProgress>): PlaylistItem? {
        val m = p.toMap()
        return ProchainEpisode.choisir(liste) { m[it] }
    }

    @Test fun rienDeCommenceDonneLePremier() = assertEquals(e11, choisir())

    @Test fun episodeEnCoursRepris() = assertEquals(e12, choisir(e11 to pr(95_000, 1), e12 to pr(30_000, 2)))

    @Test fun apresUnEpisodeVuANonanteOnPasseAuSuivant() = assertEquals(e13, choisir(e11 to pr(95_000, 1), e12 to pr(90_000, 2)))

    @Test fun leSuivantPasseALaSaisonSuivante() = assertEquals(e21, choisir(e13 to pr(99_000, 5)))

    @Test fun unAncienEpisodeEntameNeRetientPas() = assertEquals(e22, choisir(e11 to pr(40_000, 1), e21 to pr(97_000, 9)))

    @Test fun unEpisodeEntameRecemmentPasseAvant() = assertEquals(e12, choisir(e12 to pr(40_000, 9), e21 to pr(97_000, 1)))

    @Test fun serieFinieOnRepartDuDebut() = assertEquals(e11, choisir(e22 to pr(98_000, 3)))

    @Test fun moinsDeDixSecondesNeComptePasCommeCommence() = assertEquals(e12, choisir(e11 to pr(96_000, 1), e21 to pr(5_000, 9)))

    @Test fun dureeInconnueCompteCommeEnCours() = assertEquals(e12, choisir(e12 to pr(50_000, 2, duree = 0)))

    @Test fun egaliteDHeureLePlusLoinGagne() = assertEquals(e13, choisir(e11 to pr(96_000, 5), e12 to pr(96_000, 5)))

    @Test fun listeVide() = assertNull(ProchainEpisode.choisir(emptyList()) { null })

    @Test
    fun saisonsRemisesDansLOrdre() {
        val s1 = PlaylistItem(title = "Saison 1", seasonNumber = "1", id = "s_1", url = "folder://1")
        val s2 = PlaylistItem(title = "Saison 2", seasonNumber = "2", id = "s_2", url = "folder://2")
        val episodes = mapOf("Saison 2" to listOf(e21, e22), "Saison 1" to listOf(e11, e12))
        assertEquals(listOf(e11, e12, e21, e22), ProchainEpisode.dansLOrdre(listOf(s2, s1), episodes))
    }

    @Test
    fun libelles() {
        assertEquals("REPRENDRE S1:É2", ProchainEpisode.libelle(e12, pr(30_000, 1)))
        assertEquals("VISIONNER S2:É1", ProchainEpisode.libelle(e21, null))
        assertEquals("REVOIR S1:É1", ProchainEpisode.libelle(e11, pr(99_000, 1)))
        val sansNumero = PlaylistItem(title = "Pilote", id = "x", url = "u")
        assertEquals("VISIONNER LE PROCHAIN ÉPISODE", ProchainEpisode.libelle(sansNumero, null))
    }
}
