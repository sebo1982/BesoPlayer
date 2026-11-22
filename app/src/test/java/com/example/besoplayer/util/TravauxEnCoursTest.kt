package com.example.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 21/11/2026 : « Chargement des dossiers SERIES... » restait en bas à droite alors que la liste était chargée
 * (une seule case de message, vidée seulement quand plus aucun travail ne tournait).
 */
class TravauxEnCoursTest {

    @Test
    fun rienAuDepart() {
        val travaux = TravauxEnCours()
        assertFalse(travaux.actif.value)
        assertNull(travaux.message.value)
    }

    @Test
    fun chargementDesSeriesFiniPendantUneIndexation() {
        val travaux = TravauxEnCours()
        val indexation = travaux.commencer("[Compte] Indexation SERIES...")
        val dossiers = travaux.commencer("Chargement des dossiers SERIES...")
        assertEquals("Chargement des dossiers SERIES...", travaux.message.value)

        travaux.terminer(dossiers)
        // Avant : « Chargement des dossiers SERIES... » restait jusqu'à la fin de l'indexation
        assertEquals("[Compte] Indexation SERIES...", travaux.message.value)
        assertTrue(travaux.actif.value)

        travaux.terminer(indexation)
        assertFalse(travaux.actif.value)
        assertNull(travaux.message.value)
    }

    @Test
    fun leTravailLePlusAncienFinitEnPremier() {
        val travaux = TravauxEnCours()
        val connexion = travaux.commencer("Connexion au serveur...")
        travaux.commencer("Chargement des dossiers LIVE...")
        travaux.terminer(connexion)
        assertEquals("Chargement des dossiers LIVE...", travaux.message.value)
    }

    @Test
    fun deuxTravauxDeMemeNomNeSEffacentPasLUnLAutre() {
        val travaux = TravauxEnCours()
        val premier = travaux.commencer("Résolution du lien...")
        val second = travaux.commencer("Résolution du lien...")
        travaux.terminer(premier)
        assertTrue(travaux.actif.value)
        travaux.terminer(second)
        assertFalse(travaux.actif.value)
    }

    @Test
    fun terminerDeuxFoisEstSansEffet() {
        val travaux = TravauxEnCours()
        val a = travaux.commencer("A...")
        val b = travaux.commencer("B...")
        travaux.terminer(b)
        travaux.terminer(b)
        assertEquals("A...", travaux.message.value)
        assertEquals(1, travaux.nombre())
        travaux.terminer(a)
        assertEquals(0, travaux.nombre())
    }

    @Test
    fun changerLeMessageDUnTravailEnCours() {
        val travaux = TravauxEnCours()
        val jeton = travaux.commencer("Connexion au serveur...")
        travaux.changerMessage(jeton, "Initialisation du contenu...")
        assertEquals("Initialisation du contenu...", travaux.message.value)
        travaux.terminer(jeton)
        travaux.changerMessage(jeton, "Trop tard...")
        assertNull(travaux.message.value)
    }

    @Test
    fun laCroixCacheLesTravauxActuelsMaisPasLesSuivants() {
        val travaux = TravauxEnCours()
        val ancien = travaux.commencer("[Compte] Indexation VOD...")
        travaux.masquer()
        assertFalse(travaux.actif.value)
        assertEquals(1, travaux.nombre())

        val nouveau = travaux.commencer("Démarrage du flux...")
        assertEquals("Démarrage du flux...", travaux.message.value)
        travaux.terminer(nouveau)
        assertFalse(travaux.actif.value)
        travaux.terminer(ancien)
        assertEquals(0, travaux.nombre())
    }

    @Test
    fun pendantTermineLeTravailMemeEnCasDErreur() {
        val travaux = TravauxEnCours()
        try {
            travaux.pendant("Mise à jour du Guide EPG...") { throw IllegalStateException("réseau") }
        } catch (_: IllegalStateException) {
        }
        assertFalse(travaux.actif.value)
        assertEquals(0, travaux.nombre())
        assertEquals(42, travaux.pendant("Calcul...") { 42 })
        assertEquals(0, travaux.nombre())
    }
}
