package com.example.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Écran « Lecture sur votre TV » du téléphone : il suit ce que la télé dit lire (signalé le 22/11/2026). */
class EcranEnvoiTest {

    private val envoye = "xt_ep_mobland_s02e09"
    private val titreEnvoye = "MobLand (2025) S02 E09"
    private val envoiA = 100_000L
    private val apresDemarrage = envoiA + EcranEnvoi.DEMARRAGE_TELE_MS + 1_000

    private fun decider(reponse: EcranEnvoi.Reponse?, maintenant: Long) =
        EcranEnvoi.decider(envoye, titreEnvoye, envoiA, reponse, maintenant)

    @Test
    fun sansReponseLaVideoEnvoyeeEstMontree() {
        assertEquals(EcranEnvoi.Decision.Montrer(titreEnvoye, deLaTele = false), decider(null, envoiA + 500))
    }

    @Test
    fun uneReponseDAvantLEnvoiNeComptePas() {
        // La télé lisait TF1 avant l'envoi : ce n'est pas ce qu'elle lit maintenant
        val avant = EcranEnvoi.Reponse("tf1", "TF1", recueA = envoiA - 2_000)
        assertEquals(EcranEnvoi.Decision.Montrer(titreEnvoye, deLaTele = false), decider(avant, apresDemarrage))
    }

    @Test
    fun laTeleLitLaVideoEnvoyee() {
        val r = EcranEnvoi.Reponse(envoye, titreEnvoye, recueA = envoiA + 1_500)
        assertEquals(EcranEnvoi.Decision.Montrer(titreEnvoye, deLaTele = true), decider(r, envoiA + 1_500))
    }

    @Test
    fun laTelePasseeSurTf1EstMontree() {
        // Le cas du 22/11 : quelqu'un a mis TF1 sur la télé ; avant, le téléphone affichait encore MobLand
        val r = EcranEnvoi.Reponse("tf1", "TF1", recueA = envoiA + 600_000)
        assertEquals(EcranEnvoi.Decision.Montrer("TF1", deLaTele = true), decider(r, envoiA + 600_000))
    }

    @Test
    fun pendantLeDemarrageUneReponseSurAutreChoseAttend() {
        // Réponse partie juste avant que la télé ne traite l'envoi : on revoit à la fin du délai
        val r = EcranEnvoi.Reponse("tf1", "TF1", recueA = envoiA + 300)
        val d = decider(r, envoiA + 4_000)
        assertEquals(EcranEnvoi.Decision.Montrer(titreEnvoye, deLaTele = false, revoirDansMs = EcranEnvoi.DEMARRAGE_TELE_MS - 4_000), d)
        // Si la télé n'a rien dit d'autre ensuite, c'est qu'elle lit vraiment TF1
        assertEquals(EcranEnvoi.Decision.Montrer("TF1", deLaTele = true), decider(r, envoiA + EcranEnvoi.DEMARRAGE_TELE_MS))
    }

    @Test
    fun pendantLeDemarrageUneTeleALArretAttend() {
        val rien = EcranEnvoi.Reponse(null, null, recueA = envoiA + 300)
        val d = decider(rien, envoiA + 1_000)
        assertTrue(d is EcranEnvoi.Decision.Montrer)
        assertEquals(EcranEnvoi.DEMARRAGE_TELE_MS - 1_000, (d as EcranEnvoi.Decision.Montrer).revoirDansMs)
        assertFalse(d.deLaTele)
    }

    @Test
    fun uneTeleQuiNeLitPlusRienFermeLEcran() {
        val rien = EcranEnvoi.Reponse(null, "", recueA = apresDemarrage)
        assertEquals(EcranEnvoi.Decision.Fermer, decider(rien, apresDemarrage))
    }

    @Test
    fun unTitreSeulSuffitApresLeDemarrage() {
        // Vidéo sans fiche sur la télé : elle ne donne qu'un titre
        val r = EcranEnvoi.Reponse(null, "Journal de 20 h", recueA = apresDemarrage)
        assertEquals(EcranEnvoi.Decision.Montrer("Journal de 20 h", deLaTele = true), decider(r, apresDemarrage))
    }

    @Test
    fun ceQueLaTeleLit() {
        assertTrue(EcranEnvoi.Reponse("tf1", null, 0).litQuelqueChose)
        assertTrue(EcranEnvoi.Reponse(null, "TF1", 0).litQuelqueChose)
        assertFalse(EcranEnvoi.Reponse(null, " ", 0).litQuelqueChose)
        assertFalse(EcranEnvoi.Reponse(null, null, 0).litQuelqueChose)
        assertNull(EcranEnvoi.Reponse(null, null, 0).element)
    }
}
