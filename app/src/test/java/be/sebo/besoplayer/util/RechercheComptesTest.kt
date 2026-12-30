package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Recherche sur tous les comptes actifs par l'index de l'appareil, avec les numéros TheMovieDB (29/11/2026).
 * Le 29/11 à 20:25, une recherche chargeait à chaque lettre les listes complètes des comptes absents de la mémoire :
 * la Bravia a manqué de mémoire et Android a fermé BesoPlayer.
 */
class RechercheComptesTest {

    private fun titre(id: String) = PlaylistItem(title = id, url = "u/$id", id = id)

    @Test
    fun `une section interroge son type et les listes M3U`() {
        assertEquals(listOf("vod", "m3u"), RechercheComptes.typesIndex("vod"))
        assertEquals(listOf("m3u"), RechercheComptes.typesIndex("m3u"))
    }

    @Test
    fun `un compte rangé par type ne donne que les titres de la section`() {
        assertTrue(RechercheComptes.garderPourSection("vod", "vod", estFilm = false, estSerie = false, estRadio = false))
        assertFalse(RechercheComptes.garderPourSection("series", "vod", estFilm = true, estSerie = false, estRadio = false))
        assertFalse(RechercheComptes.garderPourSection("live", "series", estFilm = false, estSerie = true, estRadio = false))
    }

    @Test
    fun `une liste M3U se trie par la nature du titre`() {
        assertTrue(RechercheComptes.garderPourSection("m3u", "vod", estFilm = true, estSerie = false, estRadio = false))
        assertFalse(RechercheComptes.garderPourSection("m3u", "vod", estFilm = false, estSerie = true, estRadio = false))
        assertTrue(RechercheComptes.garderPourSection("m3u", "series", estFilm = false, estSerie = true, estRadio = false))
        assertTrue(RechercheComptes.garderPourSection("m3u", "live", estFilm = false, estSerie = false, estRadio = false))
        assertFalse(RechercheComptes.garderPourSection("m3u", "live", estFilm = false, estSerie = false, estRadio = true))
        assertFalse(RechercheComptes.garderPourSection("m3u", "live", estFilm = true, estSerie = false, estRadio = false))
    }

    @Test
    fun `TheMovieDB seulement à partir de 3 lettres, pas pour un numéro tapé`() {
        assertFalse(RechercheComptes.interrogerTmdb("vi"))
        assertFalse(RechercheComptes.interrogerTmdb("  vi  "))
        assertTrue(RechercheComptes.interrogerTmdb("vig"))
        assertFalse(RechercheComptes.interrogerTmdb("603"))
        assertEquals("603", RechercheComptes.numeroTape(" 603 "))
        assertNull(RechercheComptes.numeroTape("0"))
        assertNull(RechercheComptes.numeroTape("vigil"))
    }

    @Test
    fun `les numéros se cherchent aussi sous leur forme décimale, sans vide ni doublon`() {
        assertEquals(
            listOf("603", "603.0", "71446", "71446.0"),
            RechercheComptes.numerosPourIndex(listOf("603", "603.0", "", "0", " 71446 "))
        )
        assertEquals(emptyList<String>(), RechercheComptes.numerosPourIndex(emptyList()))
    }

    @Test
    fun `les titres trouvés par leur numéro passent devant, sans doublon`() {
        val r = RechercheComptes.fusionner(
            parNumero = listOf(titre("b"), titre("c")),
            parTitre = listOf(titre("a"), titre("b"), titre("d"))
        )
        assertEquals(listOf("b", "c", "a", "d"), r.map { it.id })
        assertEquals(2, RechercheComptes.fusionner(listOf(titre("a")), listOf(titre("b"), titre("c")), max = 2).size)
    }

    @Test
    fun `la télé ne précharge plus les autres comptes, le téléphone une seule fois par compte`() {
        assertFalse(RechercheComptes.aPrecharger(estTele = true, compteId = 1, dejaPrecharges = emptySet()))
        assertTrue(RechercheComptes.aPrecharger(estTele = false, compteId = 1, dejaPrecharges = emptySet()))
        // Sorti de la mémoire (3 places) mais déjà lu dans la session : le tour ne recommence pas
        assertFalse(RechercheComptes.aPrecharger(estTele = false, compteId = 1, dejaPrecharges = setOf(1L)))
    }

    @Test
    fun `une liste M3U inchangée ne se réenregistre pas dans l'index`() {
        assertFalse(RechercheComptes.reindexerM3u(dejaDansIndex = 52_000, tailleListe = 52_000))
        assertTrue(RechercheComptes.reindexerM3u(dejaDansIndex = 0, tailleListe = 52_000))
        assertTrue(RechercheComptes.reindexerM3u(dejaDansIndex = 51_990, tailleListe = 52_000))
    }

    @Test
    fun `part des titres numérotés`() {
        assertEquals("73 %", RechercheComptes.part(73, 100))
        assertEquals("67 %", RechercheComptes.part(2, 3))
        assertEquals("0 %", RechercheComptes.part(0, 0))
    }

    @Test
    fun `un serveur Enigma absent de l'index y est rangé tout de suite`() {
        val maintenant = 1_000_000_000_000L
        assertTrue(RechercheComptes.indexerEnigma(0, maintenant - 60_000L, maintenant))
        assertTrue(RechercheComptes.indexerEnigma(500, 0L, maintenant))
    }

    @Test
    fun `un serveur Enigma rangé se range de nouveau après 24 heures seulement`() {
        val maintenant = 1_000_000_000_000L
        val jour = RechercheComptes.DELAI_INDEX_ENIGMA_MS
        assertFalse(RechercheComptes.indexerEnigma(500, maintenant - jour + 60_000L, maintenant))
        assertTrue(RechercheComptes.indexerEnigma(500, maintenant - jour, maintenant))
        // Date dans le futur (horloge changée) : on refait l'index
        assertTrue(RechercheComptes.indexerEnigma(500, maintenant + 60_000L, maintenant))
    }
}