package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CleIntegreeTest {

    // Valeurs d'essai inventées, de la forme des vraies clés (Trakt : 64 caractères, TMDB : 32).
    private val idEssai = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    private val secretEssai = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"
    private val tmdbEssai = "00112233445566778899aabbccddeeff"

    @Test
    fun allerRetour() {
        assertEquals(idEssai, CleIntegree.lire(CleIntegree.brouiller(idEssai, CleIntegree.SEL_TRAKT_ID), CleIntegree.SEL_TRAKT_ID))
        assertEquals(secretEssai, CleIntegree.lire(CleIntegree.brouiller(secretEssai, CleIntegree.SEL_TRAKT_SECRET), CleIntegree.SEL_TRAKT_SECRET))
        assertEquals(tmdbEssai, CleIntegree.tmdb(CleIntegree.brouiller(tmdbEssai, CleIntegree.SEL_TMDB)))
    }

    @Test
    fun laValeurBrouilleeNeContientPasLaCle() {
        for ((valeur, sel) in listOf(idEssai to CleIntegree.SEL_TRAKT_ID, tmdbEssai to CleIntegree.SEL_TMDB)) {
            val b = CleIntegree.brouiller(valeur, sel)
            assertEquals(valeur.length * 2, b.length)
            assertFalse(b.contains(valeur))
            assertFalse(b.contains(valeur.substring(0, 16)))
        }
    }

    @Test
    fun chaqueCleBrouilleeDifferemment() {
        val memeValeur = "abcdefabcdefabcdefabcdef"
        val formes = listOf(CleIntegree.SEL_TRAKT_ID, CleIntegree.SEL_TRAKT_SECRET, CleIntegree.SEL_TMDB)
            .map { CleIntegree.brouiller(memeValeur, it) }
        assertEquals(3, formes.toSet().size)
        assertNotEquals(formes[0], formes[2])
    }

    @Test
    fun videOuAbimeDonneRien() {
        assertEquals("", CleIntegree.brouiller(null, CleIntegree.SEL_TMDB))
        assertEquals("", CleIntegree.brouiller("   ", CleIntegree.SEL_TMDB))
        assertNull(CleIntegree.tmdb(""))
        assertNull(CleIntegree.tmdb(null))
        assertNull(CleIntegree.lire("abc", CleIntegree.SEL_TMDB))
        assertNull(CleIntegree.lire("zz", CleIntegree.SEL_TMDB))
    }

    @Test
    fun espacesAutourRetires() {
        assertEquals(tmdbEssai, CleIntegree.tmdb(CleIntegree.brouiller("  $tmdbEssai \n", CleIntegree.SEL_TMDB)))
    }

    @Test
    fun cleTraktSeulementAvecLesDeux() {
        val id = CleIntegree.brouiller(idEssai, CleIntegree.SEL_TRAKT_ID)
        val secret = CleIntegree.brouiller(secretEssai, CleIntegree.SEL_TRAKT_SECRET)
        assertEquals(idEssai to secretEssai, CleIntegree.trakt(id, secret))
        assertNull(CleIntegree.trakt(id, ""))
        assertNull(CleIntegree.trakt("", secret))
        assertNull(CleIntegree.trakt("", ""))
    }

    @Test
    fun uneCleNeSeLitPasAvecLeSelDUneAutre() {
        val b = CleIntegree.brouiller(tmdbEssai, CleIntegree.SEL_TMDB)
        assertNotEquals(tmdbEssai, CleIntegree.lire(b, CleIntegree.SEL_TRAKT_ID))
    }

    @Test
    fun memeResultatQueLaConstruction() {
        // Reproduit masquerCle() de app/build.gradle.kts : les deux doivent rester identiques.
        fun commeLaConstruction(valeur: String, sel: String): String {
            val octets = valeur.trim().toByteArray(Charsets.UTF_8)
            val masque = java.security.MessageDigest.getInstance("SHA-256")
                .digest("be.sebo.besoplayer/$sel".toByteArray(Charsets.UTF_8))
            return octets.mapIndexed { i, b -> "%02x".format((b.toInt() xor masque[i % masque.size].toInt()) and 0xff) }
                .joinToString("")
        }
        assertEquals(commeLaConstruction(idEssai, "trakt/id"), CleIntegree.brouiller(idEssai, CleIntegree.SEL_TRAKT_ID))
        assertEquals(commeLaConstruction(secretEssai, "trakt/secret"), CleIntegree.brouiller(secretEssai, CleIntegree.SEL_TRAKT_SECRET))
        assertEquals(commeLaConstruction(tmdbEssai, "tmdb"), CleIntegree.brouiller(tmdbEssai, CleIntegree.SEL_TMDB))
        assertTrue(CleIntegree.brouiller(tmdbEssai, CleIntegree.SEL_TMDB).all { it in "0123456789abcdef" })
    }
}
