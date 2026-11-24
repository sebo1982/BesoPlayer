package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * File des épisodes d'une saison (24/11/2026) : une vidéo envoyée du téléphone arrivait sur la télé avec un seul
 * épisode dans sa file, et la télé s'arrêtait à la fin sans passer au suivant.
 */
class FileSaisonTest {

    private val base = "http://fournisseur.example:8080/series/u/p"

    /** Épisode Xtream tel que la fiche le fabrique : « xtream_series_ep_<compte>_<numéro> ». */
    private fun ep(compte: Long, numero: Int, saison: String = "1") = PlaylistItem(
        title = "$numero. Episode $numero",
        url = "$base/${1000 + numero}.mkv",
        id = "xtream_series_ep_${compte}_${1000 + numero}",
        group = "Saison $saison",
        seriesId = "77",
        seriesTitle = "MobLand (2025)",
        accountId = compte,
        seasonNumber = saison
    )

    private val saison1 = (1..5).map { ep(3, it) }
    private val saison2 = (1..4).map { ep(3, 10 + it, "2") }
    private val fiche = mapOf("Saison 2" to saison2, "Saison 1" to saison1)

    @Test
    fun saisonTrouveeDansLaFicheParIdentifiant() {
        assertEquals(saison1, FileSaison.saisonDe(ep(3, 2), fiche))
        assertEquals(saison2, FileSaison.saisonDe(ep(3, 12, "2"), fiche))
    }

    @Test
    fun saisonTrouveeParAdresseQuandLeNumeroDeCompteDiffere() {
        // Même épisode vu depuis la télé : comptes recréés à l'import, autre numéro, même adresse
        assertEquals(saison1, FileSaison.saisonDe(ep(9, 3), fiche))
    }

    @Test
    fun episodeInconnuPasDeSaison() {
        val autre = PlaylistItem(title = "Autre", url = "http://ailleurs/series/u/p/1.mkv", id = "xtream_series_ep_3_1")
        assertNull(FileSaison.saisonDe(autre, fiche))
        assertNull(FileSaison.saisonDans(autre, listOf(fiche, emptyMap())))
    }

    @Test
    fun ficheLaPlusRecentePasseDAbord() {
        val ancienne = mapOf("Saison 1" to saison1.take(2))
        assertEquals(saison1, FileSaison.saisonDans(ep(3, 1), listOf(fiche, ancienne)))
    }

    @Test
    fun fileDeLEpisodeJusquALaFinDeSaison() {
        val file = FileSaison.aPartirDe(ep(3, 3), saison1)
        assertEquals(listOf(1003, 1004, 1005).map { "xtream_series_ep_3_$it" }, file.map { it.id })
    }

    @Test
    fun episodeLanceGardeSonIdentifiantDansLaFile() {
        // Le téléphone envoie l'épisode avec SON numéro de compte ; la saison lue sur la télé porte le sien
        val envoye = ep(9, 2).copy(title = "MobLand (2025) S01 E02")
        val file = FileSaison.aPartirDe(envoye, saison1)
        assertEquals("xtream_series_ep_9_1002", file.first().id)
        assertEquals("MobLand (2025) S01 E02", file.first().title)
        assertEquals(listOf("xtream_series_ep_3_1003", "xtream_series_ep_3_1004", "xtream_series_ep_3_1005"), file.drop(1).map { it.id })
        assertTrue(FileSaison.aUnSuivant(file, envoye.id))
    }

    @Test
    fun episodeAbsentDeLaSaisonResteSeul() {
        val seul = ep(3, 42)
        assertEquals(listOf(seul), FileSaison.aPartirDe(seul, saison1))
    }

    @Test
    fun fileRecueVideOuAbsenteDonneLaVideoSeule() {
        val envoye = ep(3, 1)
        assertEquals(listOf(envoye), FileSaison.fileRecue(envoye, null))
        assertEquals(listOf(envoye), FileSaison.fileRecue(envoye, emptyList()))
    }

    @Test
    fun fileRecueGardeLOrdreEtRemplaceLeDoubleParLEpisodeLance() {
        val envoye = ep(9, 2).copy(title = "MobLand (2025) S01 E02")
        val file = FileSaison.fileRecue(envoye, saison1.drop(1))
        assertEquals(envoye, file.first())
        assertEquals(4, file.size)
        assertTrue(FileSaison.aUnSuivant(file, envoye.id))
    }

    @Test
    fun fileRecueSansLEpisodeLanceEstEcartee() {
        // On ne saurait pas où l'épisode se place : la télé cherchera elle-même la saison
        val envoye = ep(3, 2)
        assertEquals(listOf(envoye), FileSaison.fileRecue(envoye, saison1.drop(2)))
    }

    @Test
    fun fileRecueSansDoublon() {
        val envoye = ep(3, 1)
        val file = FileSaison.fileRecue(envoye, listOf(saison1[0], saison1[1], saison1[1], ep(7, 1)))
        assertEquals(listOf("xtream_series_ep_3_1001", "xtream_series_ep_3_1002"), file.map { it.id })
    }

    @Test
    fun aUnSuivantSeulementAvantLaFin() {
        assertTrue(FileSaison.aUnSuivant(saison1, "xtream_series_ep_3_1004"))
        assertFalse(FileSaison.aUnSuivant(saison1, "xtream_series_ep_3_1005"))
        assertFalse(FileSaison.aUnSuivant(saison1, "inconnu"))
        assertFalse(FileSaison.aUnSuivant(listOf(saison1[0]), "xtream_series_ep_3_1001"))
    }

    @Test
    fun compteGardeSonNumeroSeulementSIlSertLEpisode() {
        val comptes = listOf("A" to "http://a", "B" to "http://fournisseur.example:8080", "C" to "http://fournisseur.example:8080")
        val sert = { c: Pair<String, String> -> "$base/1001.mkv".startsWith(c.second + "/") }
        // Le numéro du téléphone tombe ici sur le compte A, d'un autre serveur : on prend celui qui sert l'épisode
        assertEquals("B", FileSaison.comptePour(comptes[0], comptes, sert)?.first)
        assertEquals("C", FileSaison.comptePour(comptes[2], comptes, sert)?.first)
        assertEquals("B", FileSaison.comptePour(null, comptes, sert)?.first)
        assertNull(FileSaison.comptePour(comptes[0], comptes.take(1), sert))
    }
}
