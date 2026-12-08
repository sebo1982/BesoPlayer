package be.sebo.besoplayer.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetourRechercheTest {
    private fun decider(
        estTele: Boolean = true,
        rechercheOuverte: Boolean = true,
        ficheOuverte: Boolean = false,
        rechercheGlobaleOuverte: Boolean = false
    ) = RetourRecherche.fermeLaRecherche(estTele, rechercheOuverte, ficheOuverte, rechercheGlobaleOuverte)

    @Test fun rechercheALEcranSeReferme() = assertTrue(decider())

    // Le cas de Sébastien (08/12/2026) : la fiche d'un résultat se ferme d'abord, la recherche reste
    @Test fun ficheParDessusGardeLaRecherche() = assertFalse(decider(ficheOuverte = true))

    @Test fun rechercheGlobaleParDessusGardeLaRecherche() = assertFalse(decider(rechercheGlobaleOuverte = true))

    @Test fun aucuneRechercheOuverte() = assertFalse(decider(rechercheOuverte = false))

    @Test fun telephoneInchange() = assertFalse(decider(estTele = false))
}
