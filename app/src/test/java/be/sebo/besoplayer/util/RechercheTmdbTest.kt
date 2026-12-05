package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.TmdbItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Titres préparés pour TheMovieDB (23/11/2026) : avec « |FR| » devant, TheMovieDB ne trouvait rien.
 */
class RechercheTmdbTest {

    private fun r(t: String?) = RechercheTmdb.requete(t)

    @Test
    fun `etiquettes de langue du fournisseur retirees`() {
        assertEquals("The Revenant", r("|FR| The Revenant").texte)
        assertEquals("Squadra antimafia – Palermo oggi", r("|IT| Squadra antimafia – Palermo oggi").texte)
        assertEquals("Gomorra La Serie", r("|IT| Gomorra La Serie").texte)
        assertEquals("Titre", r("Titre |MULTI|").texte)
        assertEquals("Titre", r("FR| Titre").texte)
    }

    @Test
    fun `annee entre parentheses sortie a part`() {
        val q = r("Flush (2025)")
        assertEquals("Flush", q.texte)
        assertEquals(2025, q.annee)
        val g = r("|FR| Godzilla II : Roi des Monstres (2019)")
        assertEquals("Godzilla II : Roi des Monstres", g.texte)
        assertEquals(2019, g.annee)
    }

    @Test
    fun `titres ordinaires inchanges`() {
        assertEquals("Dune: Part Two", r("Dune: Part Two").texte)
        assertEquals("Alien: Romulus", r("Alien: Romulus").texte)
        assertEquals("Instagram/TikTok, la guerre des réseaux", r("|FR| Instagram/TikTok, la guerre des réseaux").texte)
        assertNull(r("Le Menu").annee)
        assertEquals("1917", r("1917").texte)
    }

    @Test
    fun `titre vide`() {
        assertEquals("", r(null).texte)
        assertEquals("", r("   ").texte)
        assertEquals("", r("|FR|").texte)
    }

    // --- 05/12/2026 : « La casa de papel (FR) », introuvable chez TheMovieDB et chez Trakt ---

    @Test
    fun `langue entre parentheses ou crochets retiree`() {
        assertEquals("La casa de papel", r("La casa de papel (FR)").texte)
        assertEquals("Lupin", r("Lupin [VF]").texte)
        val d = r("Dark (VOSTFR) (2017)")
        assertEquals("Dark", d.texte)
        assertEquals(2017, d.annee)
        assertEquals("Hit (1)", r("Hit (1)").texte)
        assertEquals("Halloween (H20)", r("Halloween (H20)").texte)
    }

    @Test
    fun `noms compares sans article ni accents ni ponctuation`() {
        assertEquals("casa de papel", RechercheTmdb.normaliser("La casa de papel"))
        assertEquals(RechercheTmdb.normaliser("La Casa de Papel"), RechercheTmdb.normaliser("casa de papel"))
        assertEquals(RechercheTmdb.normaliser("Élite"), RechercheTmdb.normaliser("Elite"))
        assertEquals("dune part two", RechercheTmdb.normaliser("Dune: Part Two"))
        assertEquals("it", RechercheTmdb.normaliser("It")) // un mot seul n'est jamais pris pour un article
        assertEquals("", RechercheTmdb.normaliser(null))
    }

    private val casa = TmdbItem(id = 71446, name = "La casa de papel", originalName = "La casa de papel", firstAirDate = "2017-05-02")
    private val casaBerlin = TmdbItem(
        id = 132719, name = "La casa de papel : De Tokyo à Berlin", originalName = "La casa de papel: De Tokio a Berlín", firstAirDate = "2021-09-03"
    )
    private val berlin = TmdbItem(id = 146176, name = "Berlin", originalName = "Berlín", firstAirDate = "2023-12-29")

    @Test
    fun `seul un nom exact est choisi`() {
        // Ordre réel de TheMovieDB le 05/12/2026 pour « La casa de papel »
        val res = listOf(casa, casaBerlin, berlin)
        assertEquals(71446, RechercheTmdb.choisir(res, "La casa de papel", null, serie = true))
        assertEquals(71446, RechercheTmdb.choisir(res, "casa de papel", null, serie = true))
        assertEquals(71446, RechercheTmdb.choisir(listOf(casaBerlin, casa), "La casa de papel", null, serie = true))
        assertEquals(146176, RechercheTmdb.choisir(res, "Berlin", null, serie = true))
        assertNull(RechercheTmdb.choisir(res, "Money Heist", null, serie = true))
        assertNull(RechercheTmdb.choisir(emptyList(), "La casa de papel", null, serie = true))
        assertNull(RechercheTmdb.choisir(res, "", null, serie = true))
    }

    @Test
    fun `avec une annee, a un an pres seulement`() {
        val res = listOf(casa, casaBerlin)
        assertEquals(71446, RechercheTmdb.choisir(res, "La casa de papel", 2017, serie = true))
        assertEquals(71446, RechercheTmdb.choisir(res, "La casa de papel", 2018, serie = true))
        assertNull(RechercheTmdb.choisir(res, "La casa de papel", 2010, serie = true))
        val film = TmdbItem(id = 27205, title = "Inception", originalTitle = "Inception", releaseDate = "2010-07-15")
        assertEquals(27205, RechercheTmdb.choisir(listOf(film), "Inception", 2010, serie = false))
        assertNull(RechercheTmdb.choisir(listOf(film), "Inception", 2020, serie = false))
    }
}
