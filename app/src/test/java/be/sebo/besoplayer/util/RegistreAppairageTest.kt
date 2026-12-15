package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Registre des appareils appairés (24/11/2026) : relu à l'identique, rôles fusionnés, contenu abîmé sans plantage. */
class RegistreAppairageTest {

    private class Memoire(var contenu: String? = null) : RegistreAppairage.Stockage {
        var ecritures = 0
        override fun lire(): String? = contenu
        override fun ecrire(contenu: String) {
            this.contenu = contenu
            ecritures++
        }
    }

    private val idTele = "fedcba9876543210fedcba9876543210"
    private val idAutre = "0123456789abcdef0123456789abcdef"
    private val cle = ByteArray(32) { it.toByte() }

    @Test
    fun premiereFoisUneIdentiteNeuveEstGardee() {
        val m = Memoire()
        val r = RegistreAppairage(m)
        assertTrue(ProtocoleBesoLink.idValide(r.idLocal()))
        assertEquals(r.idLocal(), RegistreAppairage(m).idLocal())
        assertNotEquals(r.idLocal(), RegistreAppairage(Memoire()).idLocal())
    }

    @Test
    fun relitExactementCeQuIlAEcrit() {
        val m = Memoire()
        val r = RegistreAppairage(m)
        r.enregistrer(idTele, "BRAVIA 4K « salon » é", cle, ilMePilote = false, maintenant = 1_000L)
        r.enregistrer(idAutre, "Galaxy S25 de sebo1982", cle.reversedArray(), ilMePilote = true, maintenant = 2_000L)
        val relu = RegistreAppairage(m)
        assertEquals(r.idLocal(), relu.idLocal())
        val t = relu.trouver(idTele)!!
        assertEquals("BRAVIA 4K « salon » é", t.nom)
        assertTrue(t.cleOctets().contentEquals(cle))
        assertTrue(t.jeLePilote)
        assertFalse(t.ilMePilote)
        assertEquals(1_000L, t.depuis)
        val a = relu.trouver(idAutre)!!
        assertTrue(a.ilMePilote)
        assertFalse(a.jeLePilote)
        // Le plus récent d'abord dans la liste des réglages
        assertEquals(listOf(idAutre, idTele), relu.liste.value.map { it.id })
    }

    @Test
    fun appairageDansLautreSensGardeLesDeuxRoles() {
        val r = RegistreAppairage(Memoire())
        r.enregistrer(idAutre, "S25", cle, ilMePilote = true, maintenant = 1L)
        val nouvelle = ByteArray(32) { 7 }
        r.enregistrer(idAutre, "S25", nouvelle, ilMePilote = false, maintenant = 2L)
        val a = r.trouver(idAutre)!!
        assertTrue(a.ilMePilote && a.jeLePilote)
        assertTrue(a.cleOctets().contentEquals(nouvelle))
    }

    @Test
    fun oublierRetireEtEnregistre() {
        val m = Memoire()
        val r = RegistreAppairage(m)
        r.enregistrer(idTele, "TV", cle, ilMePilote = false, maintenant = 1L)
        r.oublier(idTele)
        assertNull(r.trouver(idTele))
        assertNull(RegistreAppairage(m).trouver(idTele))
        assertTrue(r.liste.value.isEmpty())
    }

    @Test
    fun contenuIllisibleDonneUnRegistreNeuf() {
        val r = RegistreAppairage(Memoire("n'importe quoi\nA x y"))
        assertTrue(ProtocoleBesoLink.idValide(r.idLocal()))
        assertTrue(r.liste.value.isEmpty())
    }

    @Test
    fun ligneAbimeeIgnoreeLesAutresGardees() {
        val m = Memoire()
        val r = RegistreAppairage(m)
        r.enregistrer(idTele, "TV", cle, ilMePilote = false, maintenant = 1L)
        m.contenu = m.contenu + "A $idAutre courte 1 0 5 5 Uw==\nA pasunid ${Hexa.texte(cle)} 1 0 5 5 Uw==\n"
        val relu = RegistreAppairage(m)
        assertNotNull(relu.trouver(idTele))
        assertNull(relu.trouver(idAutre))
        assertEquals(1, relu.liste.value.size)
    }

    @Test
    fun vuANecritPasAChaqueMessage() {
        val m = Memoire()
        val r = RegistreAppairage(m)
        r.enregistrer(idTele, "TV", cle, ilMePilote = false, maintenant = 1_000L)
        val avant = m.ecritures
        repeat(50) { r.noterVu(idTele, 1_000L + it * 1_000L) }
        assertEquals(avant, m.ecritures)
    }

    @Test
    fun laCleNApparaitJamaisDansUnJournal() {
        val r = RegistreAppairage(Memoire())
        r.enregistrer(idTele, "TV", cle, ilMePilote = false, maintenant = 1L)
        assertFalse(r.trouver(idTele).toString().contains(Hexa.texte(cle)))
    }

    @Test
    fun hexadecimalAllerRetour() {
        val octets = ByteArray(256) { it.toByte() }
        assertTrue(Hexa.octets(Hexa.texte(octets)).contentEquals(octets))
        assertNull(Hexa.octetsOuNull("abc"))
        assertNull(Hexa.octetsOuNull("zz"))
    }
}
