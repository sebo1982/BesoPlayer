package be.sebo.besoplayer.util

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
}
