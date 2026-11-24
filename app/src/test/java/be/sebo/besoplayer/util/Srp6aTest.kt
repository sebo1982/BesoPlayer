package be.sebo.besoplayer.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/** Échange de clé par code court (SRP-6a), base de l'appairage BesoLink (24/11/2026). */
class Srp6aTest {

    private val identite = "0123456789abcdef0123456789abcdef|fedcba9876543210fedcba9876543210"

    /** Déroule un échange complet ; renvoie (clé du client, clé du serveur), null si refusé. */
    private fun echange(codeServeur: String, codeClient: String, idServeur: String = identite, idClient: String = identite): Pair<ByteArray?, ByteArray?> {
        val serveur = Srp6a.Serveur(idServeur, codeServeur)
        val client = Srp6a.Client(idClient)
        assertTrue(serveur.recevoirA(client.publicA))
        val m1 = client.preuve(codeClient, serveur.sel, serveur.publicB)!!
        val m2 = serveur.verifierClient(m1) ?: return null to null
        assertTrue(client.verifierServeur(m2))
        return client.cle() to serveur.cle()
    }

    @Test
    fun groupeOfficielDe3072Bits() {
        // Une seule erreur de recopie du nombre de la RFC 5054 le rendrait non premier
        assertEquals(3072, Srp6a.N.bitLength())
        assertTrue(Srp6a.N.isProbablePrime(20))
        assertTrue(Srp6a.N.subtract(BigInteger.ONE).shiftRight(1).isProbablePrime(20))
        assertEquals(BigInteger.valueOf(5), Srp6a.G)
    }

    @Test
    fun memeCodeMemeCle() {
        val (cleClient, cleServeur) = echange("482913", "482913")
        assertNotNull(cleClient)
        assertEquals(32, cleClient!!.size)
        assertArrayEquals(cleClient, cleServeur)
    }

    @Test
    fun codeAvecZerosEnTete() {
        val (cleClient, cleServeur) = echange("000417", "000417")
        assertNotNull(cleClient)
        assertArrayEquals(cleClient, cleServeur)
    }

    @Test
    fun mauvaisCodeRefuseSansCle() {
        val serveur = Srp6a.Serveur(identite, "482913")
        val client = Srp6a.Client(identite)
        assertTrue(serveur.recevoirA(client.publicA))
        val m1 = client.preuve("482914", serveur.sel, serveur.publicB)!!
        assertNull(serveur.verifierClient(m1))
        assertNull(serveur.cle())
        assertNull(client.cle())
    }

    @Test
    fun imposteurSansLeCodeRepereParLeClient() {
        // Un faux serveur qui ne connaît pas le code ne peut pas fabriquer la bonne preuve M2
        val faux = Srp6a.Serveur(identite, "111111")
        val client = Srp6a.Client(identite)
        assertTrue(faux.recevoirA(client.publicA))
        client.preuve("482913", faux.sel, faux.publicB)
        assertFalse(client.verifierServeur(ByteArray(32)))
        assertNull(client.cle())
    }

    @Test
    fun echangeLieAuxDeuxAppareils() {
        // Même code, mais l'échange préparé pour un autre couple d'appareils ne passe pas
        val autre = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa|fedcba9876543210fedcba9876543210"
        val serveur = Srp6a.Serveur(identite, "482913")
        val client = Srp6a.Client(autre)
        assertTrue(serveur.recevoirA(client.publicA))
        val m1 = client.preuve("482913", serveur.sel, serveur.publicB)!!
        assertNull(serveur.verifierClient(m1))
    }

    @Test
    fun valeursPiegesRefusees() {
        val serveur = Srp6a.Serveur(identite, "482913")
        assertFalse(serveur.recevoirA(BigInteger.ZERO))
        assertFalse(serveur.recevoirA(Srp6a.N))
        assertFalse(serveur.recevoirA(Srp6a.N.add(BigInteger.ONE)))
        assertFalse(serveur.recevoirA(BigInteger.ONE.negate()))
        val client = Srp6a.Client(identite)
        assertNull(client.preuve("482913", ByteArray(16), BigInteger.ZERO))
        assertNull(client.preuve("482913", ByteArray(16), Srp6a.N))
    }

    @Test
    fun nouvelleCleAChaqueAppairage() {
        val (a, _) = echange("482913", "482913")
        val (b, _) = echange("482913", "482913")
        assertFalse(a!!.contentEquals(b!!))
    }
}
