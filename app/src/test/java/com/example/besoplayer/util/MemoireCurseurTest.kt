package com.example.besoplayer.util

import com.example.besoplayer.util.EntreeDifferee.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 21/11/2026 : en entrant dans un écran de la télé, le curseur passait par le premier élément avant d'aller sur
 * le dernier où l'on était (voir MemoireCurseur).
 */
class MemoireCurseurTest {

    /** Faux élément : dit s'il accepte le curseur, et compte les demandes. */
    private class Element(val accepte: Boolean = true) {
        var demandes = 0
        fun demander(): Boolean { demandes++; return accepte }
    }

    @Test
    fun revientSurLeDernierElement() {
        val m = MemoireCurseur<Element>()
        val premier = Element(); val troisieme = Element()
        m.inscrire("historique", premier)
        m.inscrire("tf1", troisieme)
        m.noter("historique")
        m.noter("tf1")
        assertTrue(m.restaurer { it.demander() })
        assertEquals(1, troisieme.demandes)
        assertEquals(0, premier.demandes)
    }

    @Test
    fun rienANoterRienARestaurer() {
        val m = MemoireCurseur<Element>()
        m.inscrire("tf1", Element())
        assertNull(m.derniere)
        assertFalse(m.restaurer { it.demander() })
    }

    @Test
    fun elementPlusAfficheOnLaisseLaReglePrecedente() {
        val m = MemoireCurseur<Element>()
        val e = Element()
        m.inscrire("tf1", e)
        m.noter("tf1")
        m.desinscrire("tf1", e)
        assertFalse(m.estInscrite("tf1"))
        assertFalse(m.restaurer { it.demander() })
        assertEquals(0, e.demandes)
    }

    @Test
    fun unElementRecomposeNEstPasEffaceParLAncien() {
        val m = MemoireCurseur<Element>()
        val ancien = Element(); val nouveau = Element()
        m.inscrire("tf1", ancien)
        m.inscrire("tf1", nouveau) // le nouveau s'inscrit avant que l'ancien parte
        m.desinscrire("tf1", ancien)
        m.noter("tf1")
        assertTrue(m.restaurer { it.demander() })
        assertEquals(1, nouveau.demandes)
    }

    @Test
    fun cleDonneeParLEcranEtRefusSansException() {
        val m = MemoireCurseur<Element>()
        val refuse = Element(accepte = false)
        m.inscrire("serie_42", refuse)
        assertFalse(m.restaurer("serie_42") { it.demander() })
        assertEquals(1, refuse.demandes)
        assertFalse(m.restaurer("absente") { it.demander() })
        assertFalse(m.restaurer("serie_42") { throw IllegalStateException("pas encore attaché") })
    }

    @Test
    fun accueilEnChargementSeulementLEnTete() {
        val m = MemoireCurseur<Element>()
        val enTete = setOf("recherche", "fermer")
        m.inscrire("recherche", Element())
        m.inscrire("fermer", Element())
        assertFalse(m.aDesElementsHors(enTete))
        m.inscrire("films_a_terminer_0_42", Element())
        assertTrue(m.aDesElementsHors(enTete))
    }

    @Test
    fun oublier() {
        val m = MemoireCurseur<Element>()
        m.inscrire("tf1", Element())
        m.noter("tf1")
        m.oublier()
        assertFalse(m.restaurer { it.demander() })
    }

    @Test
    fun entreeDiffereeLanceUneFoisPuisAttend() {
        val e = EntreeDifferee(delaiMs = 800)
        assertEquals(Decision.LANCER, e.decider("serie_42", 1_000))
        // MainPlayerScreenTv redemande l'entrée toutes les 100 ms : on ne relance pas le défilement
        assertEquals(Decision.ATTENDRE, e.decider("serie_42", 1_100))
        assertEquals(Decision.ATTENDRE, e.decider("serie_42", 1_799))
    }

    @Test
    fun entreeDiffereeLaisseFaireComposeApresLeDelaiEtLeReste() {
        val e = EntreeDifferee(delaiMs = 800)
        e.decider("serie_42", 1_000)
        assertEquals(Decision.LAISSER, e.decider("serie_42", 1_800))
        // Seconde règle d'entrée pour la même entrée (groupe de l'écran puis liste) : toujours LAISSER
        assertEquals(Decision.LAISSER, e.decider("serie_42", 1_801))
        assertEquals(Decision.LAISSER, e.decider("serie_42", 4_199))
        // Bien plus tard, une nouvelle entrée repart de zéro
        assertEquals(Decision.LANCER, e.decider("serie_42", 4_200))
    }

    @Test
    fun entreeDiffereeAutreCibleOuTermineeRepartDeZero() {
        val e = EntreeDifferee(delaiMs = 800)
        e.decider("serie_42", 1_000)
        assertEquals(Decision.LANCER, e.decider("film_7", 1_050))
        e.terminer()
        assertEquals(Decision.LANCER, e.decider("film_7", 1_100))
    }
}
