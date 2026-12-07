package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetourServeurTest {
    private fun decider(
        estTele: Boolean = true,
        ecranDesSources: Boolean = true,
        dansUnDossier: Boolean = false,
        vueDesSources: Boolean = true,
        plusieursComptes: Boolean = true,
        recherche: Boolean = false,
        curseurDansLaListe: Boolean = true,
        deplie: Long? = 3L
    ) = RetourServeur.aRefermer(estTele, ecranDesSources, dansUnDossier, vueDesSources, plusieursComptes, recherche, curseurDansLaListe, deplie)

    @Test fun serveurDeplieSeReferme() = assertEquals(3L, decider())

    @Test fun aucunServeurDeplie() = assertNull(decider(deplie = null))

    @Test fun dansUnDossierOnRemonteDAbord() = assertNull(decider(dansUnDossier = true))

    @Test fun curseurDansLeMenuDeGauche() = assertNull(decider(curseurDansLaListe = false))

    @Test fun pendantUneRecherche() = assertNull(decider(recherche = true))

    @Test fun telephoneInchange() = assertNull(decider(estTele = false))

    @Test fun autresEcrans() {
        assertNull(decider(ecranDesSources = false))
        assertNull(decider(vueDesSources = false))
        assertNull(decider(plusieursComptes = false))
    }

    @Test fun ligneDuServeur() = assertEquals("folder_account_root_12", RetourServeur.ligne(12L))
}
