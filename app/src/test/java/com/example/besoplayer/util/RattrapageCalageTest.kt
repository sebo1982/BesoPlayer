package com.example.besoplayer.util

import com.example.besoplayer.util.Rattrapage.EmissionServeur
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Calage du replay sur l'émission du serveur (lot 4b3, 17/11/2026).
 * Émission choisie dans le guide : dimanche 15/11/2026 de 20:00 à 21:00, heure de Bruxelles (19:00 à 20:00 UTC).
 */
class RattrapageCalageTest {

    private val debut = 1794769200L
    private val fin = 1794772800L

    private fun e(id: String, deMin: Long, aMin: Long, archive: Boolean? = null) =
        EmissionServeur(id, debut + deMin * 60, debut + aMin * 60, null, archive)

    private fun choix(liste: List<EmissionServeur>, finSec: Long = fin, seuil: Double = 0.5) =
        Rattrapage.emissionCorrespondante(liste, debut * 1000, finSec * 1000, seuil)

    @Test
    fun prend_l_emission_qui_recouvre_le_mieux() {
        assertEquals("bonne", choix(listOf(e("avant", -60, 2), e("bonne", 2, 58), e("apres", 58, 120)))?.id)
    }

    @Test
    fun prefere_l_emission_precise_a_un_long_bloc() {
        assertEquals("precise", choix(listOf(e("bloc", -60, 120), e("precise", 3, 60)))?.id)
    }

    @Test
    fun rien_de_proche_donne_null() {
        assertNull(choix(listOf(e("loin", 180, 240), e("bloc", -600, 600))))
    }

    @Test
    fun seuil_zero_accepte_un_petit_recouvrement_pour_stalker() {
        val liste = listOf(e("bloc", -600, 600))
        assertNull(choix(liste))
        assertEquals("bloc", choix(liste, seuil = 0.0)?.id)
    }

    @Test
    fun debut_a_dix_minutes_pres_sans_recouvrement() {
        assertEquals("suite", choix(listOf(e("suite", 8, 30)), finSec = debut + 300)?.id)
    }

    @Test
    fun emission_vide_ou_inversee_ignoree() {
        assertNull(choix(listOf(EmissionServeur("x", debut, debut), EmissionServeur("y", fin, debut))))
    }

    @Test
    fun fuseau_tire_de_l_emission_du_serveur() {
        // Début annoncé 20:00 à l'heure du serveur, 19:00 UTC : serveur à UTC+1
        assertEquals(3600000, Rattrapage.fuseauDuServeur(null, "2026-11-15 20:00:00", debut)?.rawOffset)
    }
}
