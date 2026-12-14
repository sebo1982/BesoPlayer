package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Profil d'un portail Stalker et nouvelles identifications (14/12/2026, compte « pure »). */
class ProfilStalkerTest {

    private val t0 = 1_765_700_000_000L
    private val min = 60_000L

    @Test
    fun `le profil par défaut du 14 décembre veut dire box inconnue`() {
        // Réponse lue le 14/12 à 11:03 : id 0, status 1
        assertEquals(ProfilStalker.Etat.INCONNUE, ProfilStalker.etat("0", "1"))
        assertEquals(ProfilStalker.Etat.INCONNUE, ProfilStalker.etat(" 0.0 ", null))
        assertEquals("Le portail ne reconnaît pas cette box", ProfilStalker.raison(ProfilStalker.Etat.INCONNUE))
    }

    @Test
    fun `une box reconnue n'explique rien`() {
        assertEquals(ProfilStalker.Etat.RECONNUE, ProfilStalker.etat("18734", "0"))
        assertEquals(ProfilStalker.Etat.RECONNUE, ProfilStalker.etat("18734", null))
        assertNull(ProfilStalker.raison(ProfilStalker.Etat.RECONNUE))
        assertNull(ProfilStalker.raison(null))
    }

    @Test
    fun `status 1 avec un vrai numéro veut dire box refusée`() {
        assertEquals(ProfilStalker.Etat.REFUSEE, ProfilStalker.etat("18734", "1"))
        assertEquals("Le portail refuse cette box", ProfilStalker.raison(ProfilStalker.Etat.REFUSEE))
    }

    @Test
    fun `un profil sans numéro ni statut est illisible`() {
        assertEquals(ProfilStalker.Etat.ILLISIBLE, ProfilStalker.etat(null, null))
        assertEquals(ProfilStalker.Etat.ILLISIBLE, ProfilStalker.etat("null", "null"))
        assertEquals(ProfilStalker.Etat.ILLISIBLE, ProfilStalker.etat("", " "))
        assertNull(ProfilStalker.raison(ProfilStalker.Etat.ILLISIBLE))
    }

    @Test
    fun `une seule identification par tranche de 5 min, au lieu de 3 en 40 s`() {
        assertTrue(ProfilStalker.peutRenouveler(null, t0))
        assertFalse(ProfilStalker.peutRenouveler(t0, t0 + 40_000))
        assertFalse(ProfilStalker.peutRenouveler(t0, t0 + 4 * min))
        assertTrue(ProfilStalker.peutRenouveler(t0, t0 + 5 * min))
        // Session de la veille expirée (« Authorization failed. ») : renouvelée tout de suite
        assertTrue(ProfilStalker.peutRenouveler(t0 - 9 * 60 * min, t0))
        // Horloge revenue en arrière : jamais bloqué
        assertTrue(ProfilStalker.peutRenouveler(t0 + 60 * min, t0))
    }

    @Test
    fun `seule une box refusée par le portail compte pour désactiver le compte`() {
        // Cas de « pure » le 14/12 : profil par défaut (id 0, status 1) = box INCONNUE, la connexion reste acceptée
        assertTrue(ProfilStalker.accepte(ProfilStalker.etat("0", "1")))
        assertTrue(ProfilStalker.accepte(ProfilStalker.Etat.RECONNUE))
        assertTrue(ProfilStalker.accepte(ProfilStalker.Etat.ILLISIBLE))
        assertTrue(ProfilStalker.accepte(null))
        assertFalse(ProfilStalker.accepte(ProfilStalker.etat("123", "1")))
    }
}
