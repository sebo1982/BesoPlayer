package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RythmeGuideTest {

    private fun emission(chaine: String, debut: Long, fin: Long, titre: String = "$chaine@$debut") =
        EpgProgram(channelId = chaine, title = titre, startTime = debut, endTime = fin)

    @Test
    fun appli_cachee_rien_meme_avec_une_video() {
        assertEquals(PorteeGuide.RIEN, RythmeGuide.portee(false, true, false, false, false))
        assertEquals(PorteeGuide.RIEN, RythmeGuide.portee(false, false, false, true, true))
    }

    @Test
    fun sans_video_ou_listes_a_l_ecran_toute_la_liste() {
        // Pas de vidéo : les listes sont l'écran
        assertEquals(PorteeGuide.LISTE, RythmeGuide.portee(true, false, false, false, false))
        // Écran scindé de la télé : la liste des chaînes est à côté de la vidéo
        assertEquals(PorteeGuide.LISTE, RythmeGuide.portee(true, true, true, false, false))
        // Menus ouverts par-dessus la vidéo
        assertEquals(PorteeGuide.LISTE, RythmeGuide.portee(true, true, false, true, true))
    }

    @Test
    fun video_plein_ecran_seule_la_chaine_en_cours() {
        // Menus fermés
        assertEquals(PorteeGuide.CHAINE_EN_COURS, RythmeGuide.portee(true, true, false, false, false))
        // Barre de lecture seule sur la vidéo (menu sans son contenu)
        assertEquals(PorteeGuide.CHAINE_EN_COURS, RythmeGuide.portee(true, true, false, true, false))
    }

    @Test
    fun reveil_seulement_quand_la_portee_s_elargit() {
        assertTrue(RythmeGuide.plusLarge(PorteeGuide.CHAINE_EN_COURS, PorteeGuide.RIEN))
        assertTrue(RythmeGuide.plusLarge(PorteeGuide.LISTE, PorteeGuide.RIEN))
        assertTrue(RythmeGuide.plusLarge(PorteeGuide.LISTE, PorteeGuide.CHAINE_EN_COURS))
        assertFalse(RythmeGuide.plusLarge(PorteeGuide.CHAINE_EN_COURS, PorteeGuide.LISTE))
        assertFalse(RythmeGuide.plusLarge(PorteeGuide.RIEN, PorteeGuide.CHAINE_EN_COURS))
        assertFalse(RythmeGuide.plusLarge(PorteeGuide.LISTE, PorteeGuide.LISTE))
    }

    @Test
    fun emission_par_l_identifiant_resolu_puis_tel_quel() {
        val resolus = mapOf("tf1" to "TF1.be", "la une" to "la une", "arte" to "ARTE.fr", "inconnue" to "inconnue")
        val trouvees = listOf(
            emission("TF1.be", 0, 100, "JT"),
            emission("tf1", 0, 100, "pas celle-ci"),
            emission("la une", 0, 100, "Météo"),
            emission("arte", 0, 100, "Arte tel quel")
        )
        val r = RythmeGuide.emissionsEnCours(resolus, trouvees)
        assertEquals("JT", r["tf1"]?.title)
        assertEquals("Météo", r["la une"]?.title)
        // Rien sous l'identifiant résolu : l'identifiant tel quel, comme getCurrentProgram
        assertEquals("Arte tel quel", r["arte"]?.title)
        assertNull(r["inconnue"])
        assertEquals(3, r.size)
    }

    @Test
    fun deux_emissions_en_cours_celle_qui_a_commence_la_premiere() {
        val r = RythmeGuide.emissionsEnCours(
            mapOf("c" to "c"),
            listOf(emission("c", 50, 200, "tard"), emission("c", 10, 120, "tôt"), emission("c", 30, 150, "milieu"))
        )
        assertEquals("tôt", r["c"]?.title)
    }

    @Test
    fun rien_demande_ou_rien_trouve() {
        assertTrue(RythmeGuide.emissionsEnCours(emptyMap(), listOf(emission("c", 0, 1))).isEmpty())
        assertTrue(RythmeGuide.emissionsEnCours(mapOf("c" to "c"), emptyList()).isEmpty())
    }

    @Test
    fun plein_ecran_remplace_seulement_la_chaine_en_cours() {
        val ancien = mapOf("a" to emission("a", 0, 10, "A1"), "b" to emission("b", 0, 10, "B1"), "c" to emission("c", 0, 10, "C1"))
        // La chaîne b change d'émission, les autres restent pour le retour de la liste
        val r = RythmeGuide.remplacer(ancien, setOf("b"), mapOf("b" to emission("b", 10, 20, "B2")))
        assertEquals(listOf("A1", "B2", "C1"), listOf(r["a"]?.title, r["b"]?.title, r["c"]?.title))
        // Plus d'émission en cours pour b : retirée, les autres gardées
        val vide = RythmeGuide.remplacer(ancien, setOf("b"), emptyMap())
        assertNull(vide["b"])
        assertEquals(2, vide.size)
    }
}
