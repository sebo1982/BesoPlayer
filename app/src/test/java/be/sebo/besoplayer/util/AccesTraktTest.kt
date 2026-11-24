package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Accès Trakt (24/11/2026) : 7 jours, renouvelé avant l'échéance, reconnexion seulement si Trakt le refuse. */
class AccesTraktTest {

    private val septJours = 7L * 24 * 3600
    private val maintenant = 1_795_000_000L

    @Test
    fun echeance_depuisLaCreationDonneeParTrakt() {
        assertEquals(1_000L + septJours, AccesTrakt.echeance(1_000L, septJours, maintenant))
    }

    @Test
    fun echeance_sansDateDeCreation_partDeMaintenant() {
        assertEquals(maintenant + septJours, AccesTrakt.echeance(0L, septJours, maintenant))
        assertEquals(maintenant + septJours, AccesTrakt.echeance(null, septJours, maintenant))
    }

    @Test
    fun echeance_sansDuree_inconnue() {
        assertNull(AccesTrakt.echeance(1_000L, 0L, maintenant))
        assertNull(AccesTrakt.echeance(1_000L, null, maintenant))
    }

    @Test
    fun renouvellement_uneHeureAvantLEcheance() {
        val echeance = maintenant + septJours
        assertFalse(AccesTrakt.aRenouveler(echeance, maintenant))
        assertFalse(AccesTrakt.aRenouveler(echeance, echeance - 3601))
        assertTrue(AccesTrakt.aRenouveler(echeance, echeance - 3600))
        assertTrue(AccesTrakt.aRenouveler(echeance, echeance + 10))
    }

    @Test
    fun echeanceInconnue_onAttendUnRefusDeTrakt() {
        assertFalse(AccesTrakt.aRenouveler(null, maintenant))
    }

    @Test
    fun issueDuRenouvellement() {
        assertEquals(AccesTrakt.Issue.RENOUVELE, AccesTrakt.issue(200))
        assertEquals(AccesTrakt.Issue.PERDU, AccesTrakt.issue(400))
        assertEquals(AccesTrakt.Issue.PERDU, AccesTrakt.issue(401))
        assertEquals(AccesTrakt.Issue.PLUS_TARD, AccesTrakt.issue(403))
        assertEquals(AccesTrakt.Issue.PLUS_TARD, AccesTrakt.issue(429))
        assertEquals(AccesTrakt.Issue.PLUS_TARD, AccesTrakt.issue(503))
    }
}
